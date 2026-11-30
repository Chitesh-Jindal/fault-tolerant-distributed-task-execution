# Fault-Tolerant Distributed Task Execution System

A Java project that explores how a coordinator can distribute tasks across worker processes and recover work when a worker fails. Video/media processing will be used as the demonstration workload.

## Current implementation

- Validates a submitted input file.
- Generates a unique UUID for each task.
- Creates an isolated workspace for the task.
- Copies the input into that workspace.
- Represents the task lifecycle using an enum.

## Technology stack

| Technology | Role | Status |
|---|---|---|
| Java 17+ | Core application and worker logic | In use |
| Maven | Build and dependency management | In use |
| PostgreSQL | Durable task metadata | Next |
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

## Run the current task submission flow

From the repository root:

```bash
java -cp target/classes com.faulttolerant.tasks.Main test-files/sample.txt output/tasks
```

The program prints the generated task ID, initial status and task workspace. Each submission gets a separate UUID-named workspace.

## PostgreSQL configuration

The database connection reads these environment variables:

- `DB_URL` (defaults to `jdbc:postgresql://localhost:5432/distributed_tasks`)
- `DB_USER`
- `DB_PASSWORD`

Copy `.env.example` as a reference. Do not commit real credentials. The next development milestone is persisting submitted task metadata in PostgreSQL.

## Fault-tolerance evaluation

The planned evaluation measures:

1. Recovery success rate
2. Recovery time
3. Reprocessing/lost-work overhead
4. Final-output correctness after failures
