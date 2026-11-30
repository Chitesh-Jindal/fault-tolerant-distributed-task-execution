# Fault-Tolerant Distributed Task Execution System

A Java project exploring how a coordinator distributes tasks to workers and recovers work when a worker fails. Video/media processing is the demonstration workload.

## Current implementation

- HTTP file submission through a Spring Boot coordinator API.
- Task status lookup and completed MP4 result download endpoints.
- Input validation and isolated task workspaces.
- Unique UUID task identifiers and task lifecycle status.
- Durable task metadata stored in PostgreSQL using JDBC.
- Worker registration and heartbeat endpoints.
- Scheduled heartbeat monitoring marks stale workers offline and requeues their unfinished tasks.
- Workers pull queued tasks; task assignment is committed transactionally in PostgreSQL.
- A standalone Java worker downloads assigned input files over HTTP, uses FFmpeg to transcode videos locally, uploads `processed.mp4` to the coordinator, and reports task success or failure.
- An FFmpeg integration test generates a short video and verifies the transcoded MP4 output.
- Automated API-to-PostgreSQL integration tests in GitHub Actions.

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

A successful request returns HTTP `201 Created` with the task UUID, initial status, and uploaded filename. Use `GET /api/tasks/{taskId}` to check progress and `GET /api/tasks/{taskId}/result` to download the MP4 after completion. The coordinator copies the upload into a UUID-specific workspace and persists the task record before returning success.

## Worker coordination API

- `POST /api/workers/register` with JSON `{"workerId":"<uuid>","workerName":"worker-1"}` registers an idle worker.
- `POST /api/workers/{workerId}/heartbeat` records that the worker is alive.
- `POST /api/workers/{workerId}/tasks/next` lets an idle worker claim one queued task. It returns `204 No Content` when the queue is empty.
- `GET /api/workers/{workerId}/tasks/{taskId}/input` streams the input to the worker only when that worker owns the running task.
- `PUT /api/workers/{workerId}/tasks/{taskId}/output` streams the processed MP4 back to the coordinator, again checking task ownership.
- `POST /api/workers/{workerId}/tasks/{taskId}/complete` marks the assigned running task completed and returns the worker to `IDLE`.
- `POST /api/workers/{workerId}/tasks/{taskId}/fail` requeues a task after a processing failure (or marks it `FAILED` after the third attempt) and returns the worker to `IDLE`.

Task claiming uses a PostgreSQL transaction and row locks with `SKIP LOCKED`, so concurrent workers do not claim the same task. A successful claim changes the task to `RUNNING` and the worker to `BUSY`. Completion verifies that the task is running on the reporting worker, then updates task and worker states in one transaction.

## Run a worker

Install FFmpeg and make sure `ffmpeg` is available on the system PATH. Start the coordinator first, then start a worker in a separate terminal:

```bash
mvn -q dependency:copy-dependencies package
java -cp "target/classes:target/dependency/*" com.faulttolerant.tasks.WorkerMain
```

Set `COORDINATOR_URL` to point to the coordinator when it is not running on localhost. Optional environment variables are `WORKER_NAME` and `FFMPEG_PATH`. The worker registers, sends heartbeats, polls for tasks, downloads input to its own temporary workspace, processes it, uploads `processed.mp4` to the coordinator's task workspace, and reports completion or failure. Worker and coordinator do not need to share a filesystem.

## Automated verification

GitHub Actions starts PostgreSQL, applies the schema, builds the application, and runs integration tests. The API integration test uploads a file through HTTP, checks the response, and verifies that the task was stored in PostgreSQL.

The coordinator checks worker heartbeats every 5 seconds. Workers that have not sent a heartbeat for 30 seconds are marked `OFFLINE`; their running tasks are returned to `QUEUED` so another worker can claim them. Each claim increments the task's attempt count; after three unsuccessful worker attempts, recovery marks the task `FAILED` instead of retrying forever.

## Fault-tolerance evaluation

The planned evaluation measures recovery success rate, recovery time, reprocessing/lost-work overhead, and final-output correctness after failures.
