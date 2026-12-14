# jsonb and comparing an unchanged value

A goal is stored in one `jsonb` column, `goals.goal_json`, mapped to a `String` field. The app sends the whole goal on every update, even when nothing changed. An unchanged update must keep the version. Otherwise another device's pending change to the goal gets a needless `CONFLICT`. This note shows why neither Hibernate's dirty check nor a `Map` comparison keeps the version, and how the goals are compared now.

## The version comes from the dirty check

The handler never sets the version itself. At flush, Hibernate compares each field of a loaded entity with the snapshot it took at load, using `equals`. If a field differs, it sends an `UPDATE` and increments `@Version` with it. If no field differs, it sends nothing and the version stays.

So the obvious way is to write the pushed goal into the field every time and let the dirty check decide:

```java
goal.changeGoalJson(jsonMapper.writeValueAsString(pushedGoal));   // Hibernate compares the strings at flush
```

That works only if the stored string and the new string are equal whenever the goals are. With `jsonb`, they are not.

## jsonb keeps a parsed value, not the text

`json` stores the text as sent. `jsonb` parses the text on insert and stores the parsed value in a binary form. The text is gone. On read, PostgreSQL writes new text from the value, in its own format:

- a space after each `:` and `,`
- object keys sorted, shorter keys first
- the last value of a duplicate key only

Measured in PostgreSQL:

```
sent:            {"type":"weight","conditions":[1,2]}
read as json:    {"type":"weight","conditions":[1,2]}
read as jsonb:   {"type": "weight", "conditions": [1, 2]}

sent:            {"conditions":[1], "type":"weight", "a":1, "a":2}
read as jsonb:   {"a": 2, "type": "weight", "conditions": [1]}
```

PostgreSQL does this so it can find a key without parsing the text again, and so `jsonb` can be indexed (GIN) and queried with operators such as `@>`.

The entity's field therefore holds PostgreSQL's text after a load, while Jackson writes `{"type":"weight",...}` without spaces. The strings differ for the same goal, the dirty check sees a change, and the version goes up.

## Comparing parsed maps is not enough either

The first fix parsed both sides into `Map<String, Object>` and wrote the field only when the maps differed. Formatting and key order no longer matter. Numbers still do.

JSON has one number type. Jackson picks the Java type from the text: a number with a decimal point or an exponent reads as `Double`, one without reads as `Integer`. The value can change form on its way through the database:

```
pushed:            "value": 10000000.0     Jackson reads Double 1.0E7
written by server: "value": 1.0E7          Double.toString uses an exponent from 10^7 up
stored as jsonb:   10000000                PostgreSQL keeps the numeric value, and 1.0E7 has no digits after the point
read on update:    "value": 10000000       Jackson reads Integer 10000000

Map.equals → Double(1.0E7).equals(Integer(10000000)) → false → version + 1
```

Controls, the cases that should not show the problem, show that the exponent is the cause:

| Pushed | Written by the server | Read back from jsonb | Types compared | Equal |
|---|---|---|---|---|
| `10000000.0` | `1.0E7` | `10000000` | Double vs Integer | no |
| `100.5` | `100.5` | `100.5` | Double vs Double | yes |
| `10000000` | `10000000` | `10000000` | Integer vs Integer | yes |

Written as `10000000.0` directly, `jsonb` returns `10000000.0`. The scale is lost only because Java writes the exponent form.

The app does not hit this. `JSON.stringify` writes a whole number without a decimal point (`10000000.0` becomes `10000000`), so the app's numbers arrive as `Integer`. Any other client that sends `10000000.0` would.

## Comparing JSON trees, numbers by value

Jackson's tree model, `JsonNode`, keeps JSON as nodes: `ObjectNode`, `ArrayNode`, `IntNode`, `DoubleNode`, `TextNode`. `JsonNode.equals(Comparator, JsonNode)` walks two trees together, matching object keys and array positions, and compares each pair of leaves with the comparator. A comparator that compares numbers as `BigDecimal` makes `1.0E7`, `10000000`, and `10000000.0` equal:

```java
private static final Comparator<JsonNode> NUMBERS_BY_VALUE = (a, b) -> a.isNumber() && b.isNumber()
        ? a.decimalValue().compareTo(b.decimalValue())
        : a.equals(b) ? 0 : 1;

private boolean isSameGoal(Goal goal, Map<String, Object> pushedGoal) {
    return jsonMapper.readTree(goal.getGoalJson()).equals(NUMBERS_BY_VALUE, jsonMapper.valueToTree(pushedGoal));
}
```

`compareTo` rather than `BigDecimal.equals`, because `equals` also compares the scale: `10000000` and `10000000.0` are not `equals`, but `compareTo` returns 0.

The update writes the field only when `isSameGoal` is false, and records no values otherwise (`GoalSyncHandler`, test `updateWithSameLargeDouble`).

## The same shape elsewhere

A body measurement's `measuredAt` had the same problem with time. Java's `Instant` keeps nanoseconds, and a PostgreSQL timestamp keeps microseconds. A pushed `10:00:00.123456789Z` was stored as `10:00:00.123457`. A resend of the same time then differed from the loaded one, and the version went up. That fix cuts the time to the microsecond when the value is parsed, so the sent form and the stored form match (`BodyMeasurementChange.Values`).

Both bugs have one cause: the server compared what it received with what it had sent to the database, but the database stores a normalized form. To tell whether a value changed, compare in the form the database keeps: parse both sides, compare numbers by value, and cut values to the stored precision.
