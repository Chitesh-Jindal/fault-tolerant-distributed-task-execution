# Fault-Tolerant Distributed Task Execution System

A Java project that explores how a coordinator can distribute tasks across worker processes and recover work when a worker fails. Video/media processing will be used as the demonstration workload.

## Current implementation

- Validates a submitted input file.
- Generates a unique UUID for each task.
- Creates an isolated workspace for the task.
- Copies the input into that workspace.
- Represents the task lifecycle using an enum.
- Saves task metadata in PostgreSQL using JDBC.

## Technology stack

| Technology | Role | Status |
|---|---|---|
| Java 17+ | Core application and worker logic | In use |
| Maven | Build and dependency management | In use |
| PostgreSQL | Durable task metadata | In use |
| JDBC | Java-to-PostgreSQL communication | In use |
| Spring Boot | Coordinator REST API | Planned |
| Redis | Shared coordination state, if required by the design | Planned |
| Kafka | Asynchronous task/event messaging, if required by the design | Planned |
| Docker | Repeatable multi-service deployment | Planned |

## Project structure

```text
.
├── .github/workflows/java.yml
├── database/schema.sql
├── src/com/faulttolerant/tasks/
│   ├── DatabaseConnection.java
│   ├── Main.java
│   ├── Task.java
│   ├── TaskRepository.java
│   ├── TaskStatus.java
│   └── TaskSubmissionService.java
├── src/test/java/com/faulttolerant/tasks/TaskRepositoryIntegrationTest.java
├── test-files/sample.txt
├── .env.example
├── .gitignore
└── pom.xml
```

## Build

Requirements: JDK 17+ and Maven.

```bash
mvn clean verify
```

GitHub Actions starts a temporary PostgreSQL 16 service, applies the schema, and runs the Maven build plus a JDBC integration test on pushes and pull requests to `main`.

## Database setup

Create the `distributed_tasks` database if it does not already exist, then execute `database/schema.sql` against that database. The script creates the required `task` table if it does not exist.

For example, from a terminal:

```bash
psql -U postgres -d distributed_tasks -f database/schema.sql
```

The table stores:

- `task_id`: unique task UUID
- `original_input_path`: location of the submitted source file
- `input_path`: location of the task's copied input file
- `output_directory`: task-specific workspace/output directory
- `status`: current task lifecycle state
- `created_at`, `updated_at`: database timestamps

## Run the task submission flow

Configure `DB_URL`, `DB_USER`, and `DB_PASSWORD` in your IntelliJ Run Configuration or shell environment. See `.env.example` for the expected names. Do not commit real credentials.

Then run from the repository root:

```bash
java -cp "target/classes:$(find ~/.m2/repository/org/postgresql/postgresql -name 'postgresql-*.jar' | sort | tail -n 1)" com.faulttolerant.tasks.Main test-files/sample.txt output/tasks
```

The application validates and copies the input, then inserts the task metadata into PostgreSQL.

## Verify the inserted task

Run this query in the `distributed_tasks` database:

```sql
SELECT task_id, original_input_path, input_path, output_directory,
       status, created_at, updated_at
FROM task
ORDER BY created_at DESC
LIMIT 5;
```

A successful submission should appear with status `ACCEPTED`. The automated integration test also inserts a row, reads it back, checks the stored fields, and deletes the test row.

## Fault-tolerance evaluation

The planned evaluation measures:

1. Recovery success rate
2. Recovery time
3. Reprocessing/lost-work overhead
4. Final-output correctness after failures
