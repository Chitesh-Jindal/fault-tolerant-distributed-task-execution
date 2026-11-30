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
| Redis | Fast shared state/coordination where appropriate | Planned |
| Kafka | Asynchronous task/event messaging where appropriate | Planned |
| Docker | Repeatable multi-service deployment | Planned |

## Project structure

```text
.
├── src/
│   └── com/faulttolerant/tasks/
│       ├── DatabaseConnection.java
│       ├── Main.java
│       ├── Task.java
│       ├── TaskRepository.java
│       ├── TaskStatus.java
│       └── TaskSubmissionService.java
├── test-files/
│   └── sample.txt
├── .env.example
├── .gitignore
└── pom.xml
```

## Build

Requirements: JDK 17+ and Maven.

```bash
mvn clean package
```

## Run the task submission flow

Configure the database environment variables first (see below), then run from the repository root:

```bash
java -cp target/classes:$(find ~/.m2/repository/org/postgresql/postgresql -name 'postgresql-*.jar' | sort | tail -n 1) com.faulttolerant.tasks.Main test-files/sample.txt output/tasks
```

The program validates and copies the input file, creates a task record in PostgreSQL, and prints the task ID and workspace. Each submission gets a separate UUID-named workspace.

## PostgreSQL configuration

The database connection reads these environment variables:

- `DB_URL` (defaults to `jdbc:postgresql://localhost:5432/distributed_tasks`)
- `DB_USER`
- `DB_PASSWORD`

Set them in your IntelliJ Run Configuration or shell environment. Do not commit real credentials.

The existing database must contain a `task` table with these columns:

| Column | Type / constraint |
|---|---|
| `task_id` | `UUID PRIMARY KEY` |
| `original_input_path` | `TEXT NOT NULL` |
| `input_path` | `TEXT NOT NULL` |
| `output_directory` | `TEXT NOT NULL` |
| `status` | `VARCHAR(10) NOT NULL`, restricted to `ACCEPTED`, `QUEUED`, `RUNNING`, `COMPLETED`, `FAILED` |
| `created_at` | `TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP` |
| `updated_at` | `TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP` |

The repository inserts the task ID, original input path, copied input path, task workspace (stored in `output_directory`), and initial status. PostgreSQL supplies the timestamp defaults.

## Fault-tolerance evaluation

The planned evaluation measures:

1. Recovery success rate
2. Recovery time
3. Reprocessing/lost-work overhead
4. Final-output correctness after failures
