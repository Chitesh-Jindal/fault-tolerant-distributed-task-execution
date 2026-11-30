# Fault-Tolerant Distributed Task Execution System

A Java project exploring how a coordinator distributes tasks to workers and recovers work when a worker fails. Video/media processing is the demonstration workload.

## Current implementation

- HTTP file submission through a Spring Boot coordinator API.
- Input validation and isolated task workspaces.
- Unique UUID task identifiers and task lifecycle status.
- Durable task metadata stored in PostgreSQL using JDBC.
- Automated API-to-PostgreSQL integration test in GitHub Actions.

## Technology

- Java 17 and Maven
- Spring Boot REST API
- PostgreSQL and JDBC
- JUnit 5 and GitHub Actions for automated testing

## Structure

```text
database/schema.sql
src/com/faulttolerant/tasks/
├── DatabaseConnection.java
├── Main.java
├── Task.java
├── TaskController.java
├── TaskCoordinatorApplication.java
├── TaskCoordinatorService.java
├── TaskRepository.java
├── TaskStatus.java
├── TaskSubmissionResponse.java
└── TaskSubmissionService.java
src/test/java/com/faulttolerant/tasks/
├── TaskApiIntegrationTest.java
└── TaskRepositoryIntegrationTest.java
```

## Database

Create the `distributed_tasks` database and apply `database/schema.sql`:

```bash
psql -U postgres -d distributed_tasks -f database/schema.sql
```

Configure these environment variables in the runtime:

- `DB_URL` (default: `jdbc:postgresql://localhost:5432/distributed_tasks`)
- `DB_USER`
- `DB_PASSWORD`

Never commit real credentials.

## Run

Build:

```bash
mvn clean verify
```

Start the coordinator:

```bash
mvn spring-boot:run
```

Submit a file:

```bash
curl -X POST http://localhost:8080/api/tasks \
  -F "file=@test-files/sample.txt"
```

A successful request returns HTTP `201 Created` with the task UUID, initial status, and uploaded filename. The coordinator copies the upload into a UUID-specific workspace and persists the task record before returning success.

## Automated verification

GitHub Actions starts PostgreSQL, applies the schema, builds the application, and runs integration tests. The API integration test uploads a file through HTTP, checks the response, and verifies that the task was stored in PostgreSQL.

## Fault-tolerance evaluation

The planned evaluation measures recovery success rate, recovery time, reprocessing/lost-work overhead, and final-output correctness after failures.
