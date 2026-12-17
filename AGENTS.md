# LiftCode Server

This repository is the production backend for the LiftCode app. The app client is the sibling repository at `../LiftCode`.

## Feature Work

- When the user describes a feature, first inspect the relevant screens, data flow, and API calls in `../LiftCode`, and report what the client does.

## Database Schema

- Change the schema only with a new Flyway migration in `src/main/resources/db/migration`, named `V<next number>__<description>.sql`. Never edit a migration that a database has run.
- Hibernate runs with `ddl-auto=validate`, so the tests fail when the migrations and the entities differ.

## Documentation and Git

- Write all repository documentation and commit messages in English.
- Name branches using a change-type prefix and a lowercase, hyphen-separated description. Use prefixes such as `feat/` for features, `style/` for formatting, and `chore/` for maintenance. For example, use `feat/database-connection` for database connection work.
