# AGENTS.md

Kotlin library and Ktor REST service that manage one organisation's resources in Altinn's Resource Registry. The
organisation, the owner, is set with `ALTINN_ORGANISATION_NUMBER` and `ALTINN_ORG_CODE`, so keep any one organisation
out of the code. See [README.md](README.md) for how to run it.

## Modules

- `altinn-management-client`: the library. It talks to Maskinporten and Altinn. It uses Kotlin's explicit API mode, so
  make `public` only what other services need.
- `altinn-management-rest-server`: a Ktor server that offers a JSON API on top of the client.
- `mock-api`: a mock of Altinn, Maskinporten and the filtering service for local runs, with its data in memory. Its
  Altinn routes copy Altinn's behaviour from Altinn's source code, so check that source when you add to them.

## Commands

```bash
./gradlew build          # compile, ktlint and tests; must pass before a change is done
./gradlew ktlintFormat   # fix formatting
./gradlew :altinn-management-rest-server:generateOpenApiSpec   # rewrite openapi.json after an API change
scripts/dev.sh           # run the server on :8080 with the variables in .env
```

## Conventions

- `main()` sets the Logback path, reads the settings into `AppConfig` and starts the server. The Logback path comes
  first, since Logback only reads it when the first logger is created and ignores it after that without an error.
  `Application.module()` installs the plugins and adds the routes, so tests and production run the same code.
- A new setting goes in `application.yaml` as `"$?ENV_VAR"`, in `.env.example` and in the environment variable table
  in the README. Its errors name the `application.yaml` key and end with `(see .env.example)`, like the helpers in
  `config/Config.kt`.
- The server's code is grouped by feature. `maskinportenschema/`, `genericaccessresource/`, `accesslist/` and
  `accesspackage/` each hold their routes (`Route.maskinportenSchemas(...)`, `Route.genericAccessResources(...)`,
  `Route.accessLists(...)`, `Route.accessPackages(...)`), their OpenAPI operations, their models and their request
  validation. `problem/` holds the error answers, `observability/`
  the call logging and the outgoing call log, `filtering/` the filtering service, and `config/` the settings and the
  clients built from them. The root keeps `Main.kt`, `OpenApi.kt` with the builders the operations share,
  `RequestInput.kt` with the shared checks, and `ResourceFields.kt` with the fields both resource types have. Tests sit
  in the package of the code they test.
- The OpenAPI spec is generated from the routes and each feature's `*OpenApi.kt`. Describe an error response with
  the shared builders in `OpenApi.kt`, like `badRequest(...)`, `notFound(...)` and `internalError()`. A test fails if
  the checked-in `openapi.json` is out of date.
- Errors follow Problem Details (RFC 9457), as `application/problem+json`. Build them with `ErrorResponse.of(...)`:
  `type` is a `tag:kartverket.no,2026:` name for each kind of error, from `ProblemType`, and `title` comes from the
  type. Leave out `detail` when the title says it all.
- The `type` names and the response fields are a contract with callers. Change them only on purpose.
- Comment only a reason the code cannot show.
- Never log request bodies or tokens.

## Tests

- Name a test with a sentence in backticks.
- Test what the client does for every endpoint, like treating another organisation's resource as missing, dropping
  a token Altinn refuses and failing when Altinn does, in the client's own tests. The server's tests start the app
  with `testServer(...)` and test what each endpoint adds, and how each kind of failure from the client becomes an
  answer, once.
- JUnit skips a test that returns a value, without a word. Write a test as `fun ...(): Unit = runBlocking { ... }`
  or with a block body, since `= runBlocking { ... }` returns whatever the last line gives.

## Decisions (ADRs)

Important decisions are recorded in `docs/adr`, with `template-brief.md` or `template-detailed.md`. When a change
makes such a decision, suggest an ADR, but don't write one unless asked. Never rewrite an accepted ADR: write a new one
that supersedes it.
