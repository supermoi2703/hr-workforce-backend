# AGENTS.md

Guidance for AI coding agents (Claude Code, GitHub Copilot, Codex, etc.) working in this repository.

## Project

Spring Boot 4.1.1 / Java 21 backend for an HRMS + Workforce management system
(`com.hrmworkforce.backend`). The codebase is currently a skeleton (only
`BackendApplication` exists) — domain packages described below will be added as
modules are built.

## Commands

```bash
./mvnw spring-boot:run          # run the app (needs src/main/resources/application.yaml, see below)
./mvnw test                     # run all tests
./mvnw test -Dtest=ClassName    # run a single test class
./mvnw test -Dtest=ClassName#methodName   # run a single test method
./mvnw verify                   # test + JaCoCo coverage report/check
./mvnw spotless:apply           # auto-format code (palantir-java-format) — currently skip=true in pom.xml
./mvnw spotless:check           # check formatting, no changes (CI runs this; also skip=true for now)
```

On Windows use `mvnw.cmd` instead of `./mvnw` outside of Git Bash.

Local setup: copy `src/main/resources/application.yaml.example` to
`application.yaml` (gitignored) and fill in real DB credentials — never commit
`application.yaml`/`application.yml` or paste real secrets/connection strings
into prompts.

## Architecture

### Package-per-domain (vertical slice), not layer-per-folder

Code is organized by business domain, not by technical layer. Do **not** create
top-level `controller/`, `service/`, `repository/` packages spanning the whole
app. Each domain package lives directly under
`src/main/java/com/hrmworkforce/backend/` and contains exactly these
subpackages:

| Subpackage | Role |
|---|---|
| `api/` | `@RestController`, request/response DTOs — HTTP boundary |
| `application/` | `@Service` — business logic, use cases, transaction boundaries |
| `domain/` | `@Entity`, Spring Data repository interfaces, plain domain objects |

Dependency direction is strictly `api` → `application` → `domain`; never the
reverse, and `domain` must never reference `api`.

Cross-domain rule: a domain must **not** reach directly into another domain's
`domain/` package (entities, repositories). To use another domain's data, call
that domain's `application` service instead — this keeps business rules and
validation from being duplicated or bypassed.

Planned/expected domain packages (per `docs/01-quy-uoc-du-an-va-cau-truc-file.md`):
`common` (config, exception, web, security, util — cross-cutting, no business
logic of its own), `identity` (auth & RBAC), `organization`, `employee`,
`attendance`, `leave`, `payroll`, `performance`, `reporting`, `notification`,
`workforce`, `ai`.

### Migrations

Flyway migrations go in `src/main/resources/db/migration/`, named
`V<n>__<short_description>.sql`. Never edit a migration that has already been
merged to `main` and run in a shared environment — add a new migration instead.

### Build plugin notes

- Lombok + MapStruct: annotation processor order in `pom.xml` is
  `lombok` → `lombok-mapstruct-binding` → `mapstruct`. Do not reorder — a
  different order makes MapStruct blind to Lombok-generated getters/setters.
- JaCoCo coverage minimum (`jacoco.line.coverage.min`) is intentionally `0.00`
  while there's no business logic yet; it will be raised later. Excluded from
  coverage: `BackendApplication`, `**/config/**`, `**/dto/**`, `**/entity/**`.

## Conventions (see `docs/01-quy-uoc-du-an-va-cau-truc-file.md` for full detail)

- Java packages: lowercase, no underscores. Classes: PascalCase. Methods/vars:
  camelCase. Constants: UPPER_SNAKE_CASE.
- DB tables: snake_case, plural (`leave_requests`). REST endpoints: kebab-case,
  plural nouns (`/api/leave-requests`).
- Git branches: `feature/<domain>-<short-desc>`, `fix/<short-desc>`,
  `hotfix/<short-desc>`, `chore/<short-desc>`.
- Commits follow Conventional Commits (`feat`, `fix`, `refactor`, `test`,
  `docs`, `chore`, `style`, `perf`), e.g. `feat(leave): thêm luồng duyệt cấp 2`.
- `main` is protected: no direct pushes, PRs required, squash-merge only, no
  force-push, no rewriting merged history.

## Definition of Done for a feature (`docs/01-...md` §6)

- Code in the right domain and layer (`api`/`application`/`domain`).
- Unit tests for important business logic (calculations, approval flows).
- Swagger/OpenAPI docs complete for new endpoints (springdoc is wired in).
- Errors go through the shared `ApiException`/`ErrorCode` mechanism (to be
  added under `common/exception`) — no leaking stack traces.
- Authorization on new endpoints has been manually tested with an
  insufficiently-privileged role, not just the happy path.

## Working with AI-generated code in this repo (`docs/03-quy-trinh-su-dung-ai-agent.md`)

- Never invent business rules/thresholds (leave day defaults, insurance %,
  standard work hours, etc.) that aren't already settled in the project's spec
  or team decisions — if a rule is ambiguous or unspecified, stop and flag it
  (e.g. a `TODO` with the open question) instead of guessing.
- Don't change an already-merged Flyway migration — create a new one.
- Don't change an existing API contract (DTO field names, endpoint shapes)
  that other domains depend on without flagging it.
- Every new/changed endpoint must have proper role/authorization checks
  (`@PreAuthorize` or equivalent) — a common AI-generated-code miss here.
- No string-concatenated SQL with user input; use JPA/parameterized queries.
- No empty `catch (Exception e) {}` blocks that swallow errors silently.
- No logging of sensitive data (passwords, tokens, salary, national ID) even
  at debug level.
