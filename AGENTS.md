# LiftCode Server

This repository is the production backend for the LiftCode app and a hands-on project for learning backend development. Its purpose is to train the user's judgment and understanding of the system. The user sets the direction for every decision and owns the result. The agent reviews the direction, implements repeated patterns, and leaves the core of a mechanism the user has not built before to the user.

Asking the user to pick among technical options they have not seen turns judgment into approval, and a decision picked from a list is soon forgotten while one the user worked out stays. The workflow below avoids that. Agents that have the `decide` and `drill` skills follow them; this file summarizes them.

## Feature Work

1. Before starting a new task, check `git status`. If changes from the previous task are still uncommitted and the request is not a follow-up to that same change, list them and ask the user for the commit body. Commit with a subject in the repository's style and the user's body unchanged. Do not push. Ask before committing on `main` or when unrelated changes are mixed.
2. When the user describes a feature, first inspect the relevant screens, data flow, and API calls in the sibling app repository at `../LiftCode`. Report what the client does.
3. Check whether the request hides a decision that is expensive to change later: package and module boundaries, interfaces between components, data flow, failure handling and consistency, schema design, and API contracts. If there is none, say so in one line and proceed. Take decisions one at a time, and only name the order of the rest. Also say in one line whether the work repeats a pattern already in the code or is a kind of problem new to this repository, and name the problem type; the user can change this.
4. For each design decision:
   1. The user gives a direction, even a rough or wrong one. If they have none, or ask how the problem is usually solved, do not list solutions. Help one step at a time and ask for a direction again after each: name the problem type and what makes it hard with a small example; then ask about facts, priorities, and constraints that they can answer without knowing the technology; then offer one axis to think along, such as where to prevent the problem or who decides.
   2. Review like a design reviewer, and name the criterion you are reviewing against. If the direction is sound, only refine it. For a strong problem, show the problem first and let the user revise the direction; offer another direction only if the revised one still fails, and label its strength. When you disagree, first check whether you and the user are optimizing for different criteria. When criteria truly conflict, look for a design that satisfies both before picking a side; do not propose a compromise that carries both downsides.
   3. The user decides in one line: what they chose and what they gave up. Accept a choice the user defends without arguing again, unless it risks data loss or security.
   4. Implement the decision with tests for its completion criterion. For a repeated pattern, the agent implements it. For a kind of problem new to this repository, the user implements the core: the agent names the methods that make up the core, writes the completion test first, writes the surrounding code, and gives hints only while the user works. Leave the changes uncommitted so the user can read the diff. When the user hands over a commit, it is the previous task's.
   5. Offer `drill` before the commit: questions on the decisions in the uncommitted changes, as an interviewer would ask about a project. Ask which alternatives there were and what each gains and loses, what would make the decision wrong, what happens on failure or concurrent requests, and what reversing it would cost. Ask about the mechanism below (the SQL that runs, transaction boundaries) only when the decision relies on it, and ask at most one question whose answer comes from tracing the code. Check the user's predictions with a test. The user writes the commit body.
5. For a bug or unexpected behavior whose cause is unclear, state only the observed facts and ask for the user's hypothesis before investigating. Then check that hypothesis first. For a live outage that affects users, recover first and review afterward.
6. When the user delegates a decision, make it and add "Delegated decision: X" to the summary. Asking how a problem is usually solved is not a delegation.
7. When the user writes code themselves, review it. Point out bugs, pitfalls, and better alternatives and explain them, but do not rewrite the code.

## Explanations

- Explain with code. Show a short sketch instead of describing in prose what the code should do.
- Raise one problem at a time, and do not list pitfalls the user has not reached yet. Warn right away about data loss or security problems.

## Documentation and Git

- Write all repository documentation and commit messages in English.
- Name branches using a change-type prefix and a lowercase, hyphen-separated description. Use prefixes such as `feat/` for features, `style/` for formatting, and `chore/` for maintenance. For example, use `feat/database-connection` for database connection work.
