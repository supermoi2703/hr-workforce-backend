# AGENTS.md

Guidance for AI coding agents (Claude Code, GitHub Copilot, Codex, etc.) working in this repository.

## Project

Spring Boot 4.1.1 / Java 21 backend for an HRMS + Workforce management system
(`com.hrmworkforce.backend`). The reference implementation for structure and
conventions is the `auth` and `user` modules (branch
`cuongvv/features/authentication` until it is merged to `main`) — copy their
layout when adding a module.

Project docs (Vietnamese) live in `docs/`: `00` overview, `01` conventions &
folder structure, `02` git workflow, `03` AI-agent usage, `04` task assignment
(who owns which module, shared code, public services between modules, and
open decisions in §7), `05` infrastructure, CI/CD and cloud.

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

### Module-per-domain (vertical slice) under `modules/`

```
src/main/java/com/hrmworkforce/backend/
├── common/          entity (BaseEntity), exception (BusinessException, ErrorCode,
│                    GlobalExceptionHandler), response (ApiResponse, PageResponse),
│                    security (AuthenticatedUser), util — no business logic
├── config/          Security, CORS, OpenAPI, JPA auditing, Clock...
├── infrastructure/  mail, redis, storage (S3-compatible object storage)
└── modules/<name>/  one package per business module
```

Existing modules: `auth`, `user`, `audit`, `file` (stored files on
S3-compatible storage), `employee`, `datascope`, `policy`, `approval`,
`organization` (offices, departments, teams, positions, executive board,
department heads / team leads; real `OrgQueryService`; read-only org chart
API `/api/org-chart`), `calendar` (office
working hours and holidays; real `OfficeCalendarService`, office IP check
postponed), `attendance` and `face` (face check-in: office kiosk 1:N,
personal punch 1:1), `timesheet` (personal working hours, daily timesheet),
`leave` (leave types, annual leave balance, leave and remote work requests
with approval; `LeaveQueryService`), `skill` (skill catalog, employee self-declared /
manager-confirmed skills; `SkillQueryService`), `project` (projects, members,
per-project permissions, allocation requests with approval and the 100% cap;
`ProjectQueryService`, `ProjectAccessService`, `AllocationQueryService`;
tasks, sprints, capacity, risks) and
`worklog` (time logged on tasks) and `notification` (in-app notifications; public
`NotificationService`, STOMP/WebSocket signal at `/ws`; other modules add
channels through `StompSubscriptionGuard`, e.g. the project board). See each module's
`README.md`; inject the service interface, never a `Mock*` class. Planned
(names may change, see `docs/01-...md` §2 for owners): `payroll`,
`dashboard`, `ai`.

Inside a module, create only the subpackages you need: `controller/`,
`dto/request/`, `dto/response/`, `service/`, `repository/`, `entity/`,
`enums/`, `mapper/` (MapStruct), `event/`, `constant/`, plus a `README.md`
describing the module. Do **not** create app-wide `controller/`, `service/`,
`repository/` packages.

- Dependency direction: `controller` → `service` → `repository`/`entity`.
- Cross-module rule: never use another module's repository or entity directly;
  call its public service (list in `docs/04-phan-cong-nhiem-vu.md` §4.2). If
  two modules would depend on each other, one direction goes through a Spring
  event (see `modules/auth/README.md`).
- Entities extend `BaseEntity` (uuidv7 id, audit columns, optimistic `version`).
- Controllers return `ApiResponse.ok(...)`; paged lists return `PageResponse`
  (page index starts at 0). Business errors throw `BusinessException` with an
  `ErrorCode`.

### Migrations

Flyway migrations go in `src/main/resources/db/migration/`. Never edit a
migration that has already been merged to `main` and run in a shared
environment — add a new migration instead. A migration that adds a permission
must also grant it to the `ADMIN` role. Name new migrations
`V<yyyyMMdd>_<n>__<short_description>.sql` (decided, `docs/04` §7 C1) to avoid
version clashes between parallel branches; keep `V1`–`V7` as they are.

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
- DB tables: snake_case, plural (`leave_requests`). REST endpoints: `/api/` +
  kebab-case plural nouns, no version prefix (`/api/leave-requests`).
- Git branches: `<github>/<type>/<short-desc>` with type `feature`, `fix`,
  `hotfix`, `chore` (e.g. `quangnn/feature/org-office`).
- Commits follow Conventional Commits (`feat`, `fix`, `refactor`, `test`,
  `docs`, `chore`, `style`, `perf`), e.g. `feat(leave): thêm luồng duyệt cấp 2`.
- `main` is protected: no direct pushes, PRs required, squash-merge only, no
  force-push, no rewriting merged history.

## Definition of Done for a feature (`docs/01-...md` §6)

- Code in the right module and subpackage (see Architecture above).
- Unit tests for important business logic (calculations, approval flows).
- Swagger/OpenAPI docs complete for new endpoints (springdoc is wired in).
- Errors go through the shared `BusinessException`/`ErrorCode` mechanism
  (`common/exception`) — no leaking stack traces.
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

## Handoff between agents (payroll and timesheet cluster)

Current state, working rules and task cards for Claude and Codex live in
`docs/agent/` (`README.md` for the workflow, `STATE.md` for where things stand,
`tasks/` for work orders). Read them before starting work on `timesheet` or
`payroll`. There is no separate Codex file; this `AGENTS.md` is the shared source.
