# Open session in view

Deleting the account of an Apple user asks Apple to exchange a code before it deletes anything. The service method was deliberately not transactional, so that the request would not hold a database connection while it waited. It held one anyway. The cause was a setting nobody had chosen: `spring.jpa.open-in-view`, which Spring Boot turns on by default.

## The connection pool

Opening a database connection is slow, so the server keeps a pool of them (HikariCP, 10 by default). A request borrows one and gives it back. When all 10 are borrowed, the next request waits for one, for at most 30 seconds by default, and then fails.

So what matters is how long each request keeps a connection, not only how many requests there are.

## What the setting does

A Hibernate session is the unit that tracks loaded entities and uses a connection. The setting decides how long it lives.

```
POST /account/delete              open-in-view on        open-in-view off
1. does the user exist? (query)   borrow                 borrow, give back
2. wait for Apple                 still holding it       holding nothing
3. delete the user                same connection        borrow, give back
4. response sent                  give back              -
```

With it off, the session ends with each transaction. With it on, one session is opened for the whole web request, and once it has borrowed a connection it keeps it until the response is done. Leaving out `@Transactional` ends the transaction early, but not the session.

## Why it exists

It lets a controller or a view read lazy references after the service has returned:

```java
// In a controller. The service's transaction is over.
user.getProgram().getName();
// on:  the session is still open, so Hibernate runs one more query
// off: LazyInitializationException
```

This is convenient when a view renders entities. It also hides queries outside the service, where nobody looks for them.

This server does not need it. Services build DTOs inside their transactions, and controllers return those.

## Measured

10 users delete their accounts while Apple takes 5 seconds to answer. During the wait, another user pulls.

| | open-in-view on | open-in-view off |
|---|---|---|
| Connections in use, of 10 | 10 | 0 |
| The other user's pull | 5,090 ms | 31 ms |

The pull has nothing to do with Apple. It waited because every connection was held by a request that was not using it. This is how one slow outside service stops a whole server.

## Decision (2026-12-15)

Set `spring.jpa.open-in-view=false`, in the test properties too, so that the tests run as the server does. All 506 tests passed without other changes.

## What to remember

- Do not hold a database connection while waiting for another service. That needs both: no transaction around the call, and open-in-view off.
- With it off, reading a lazy reference in a controller throws at once. The fix is to load what the response needs in the service, not to turn the setting back on.
- A default is also a decision. Spring Boot logs a warning at startup when this one is left unset.
