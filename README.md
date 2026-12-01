# Fault-Tolerant Distributed Task Execution System

A Java project exploring how a coordinator distributes tasks to workers and recovers work when a worker fails. Video/media processing is the demonstration workload.

## Current implementation

- HTTP file submission through a Spring Boot coordinator API.
- Task status lookup and completed MP4 result download endpoints.
- Input validation, an 800 MB upload limit, and isolated task workspaces.
- Unique UUID task identifiers and task lifecycle status.
- Durable task metadata stored in PostgreSQL using JDBC.
- Worker registration and heartbeat endpoints.
- Scheduled heartbeat monitoring marks stale workers offline and requeues their unfinished tasks.
- Workers pull queued tasks; task assignment is committed transactionally in PostgreSQL.
- A standalone Java worker downloads assigned input files over HTTP, uses FFmpeg to transcode videos locally, uploads `processed.mp4` to the coordinator, and reports task success or failure.
- Task claiming is protected against concurrent workers using PostgreSQL row locks and `SKIP LOCKED`.
- Status and result retrieval endpoints expose task progress and completed output.
- Docker Compose starts PostgreSQL, the coordinator, and a worker from the same application image.
- Integration tests cover PostgreSQL persistence, media processing, worker assignment, concurrent claims, retries, recovery, and output ownership.

## Technology

- Java 17 and Maven
- Spring Boot REST API
- PostgreSQL and JDBC
- FFmpeg for the media-processing workload
- Docker and Docker Compose for reproducible deployment
- JUnit 5 and GitHub Actions for automated testing

## Project structure

```text
database/schema.sql
src/com/faulttolerant/tasks/     # Coordinator API, persistence, and worker runtime
src/test/java/com/faulttolerant/tasks/
Dockerfile                       # Shared coordinator/worker image
docker-compose.yml               # PostgreSQL + coordinator + worker
.dockerignore
```

## Run the complete system with Docker

Requirements: Docker Desktop with the Docker Compose plugin.

1. Copy the example environment file:

```bash
cp .env.example .env
```

2. Start the system:

```bash
docker compose up --build
```

This starts:
- PostgreSQL and creates the tables from `database/schema.sql` on the first database-volume initialization.
- The coordinator API on `http://localhost:8080`.
- One independent worker that polls the coordinator and processes assigned videos.

Submit a video from another terminal:

```bash
curl -X POST http://localhost:8080/api/tasks \
  -F "file=@/absolute/path/to/video.mp4"
```

Uploads up to 800 MB are accepted by default. The response contains the task UUID. Check progress and download the completed result:

```bash
curl http://localhost:8080/api/tasks/<TASK_ID>
curl -o processed.mp4 http://localhost:8080/api/tasks/<TASK_ID>/result
```

View logs and stop the system:

```bash
docker compose logs -f coordinator worker
docker compose down
```

PostgreSQL data and coordinator task files are stored in named Docker volumes and survive container recreation. To remove the stored data as well, use `docker compose down -v`.

The sample `.env.example` credentials are for local development only. Change them before using the system beyond your own machine. Do not commit the real `.env` file.

## Run without Docker

Create the `distributed_tasks` database and apply the schema:

```bash
psql -U postgres -d distributed_tasks -f database/schema.sql
```

Set `DB_URL`, `DB_USER`, and `DB_PASSWORD`, then build and test:

```bash
mvn clean verify
```

Start the coordinator:

```bash
mvn spring-boot:run
```

Install FFmpeg and start a worker in a separate terminal:

```bash
mvn -q dependency:copy-dependencies package
java -cp "target/classes:target/dependency/*" com.faulttolerant.tasks.WorkerMain
```

Set `COORDINATOR_URL` if the coordinator is not running at `http://localhost:8080`. Optional worker variables are `WORKER_NAME` and `FFMPEG_PATH`.

## API overview

### Tasks
- `POST /api/tasks` accepts a multipart file upload and returns a task UUID.
- `GET /api/tasks/{taskId}` returns task status and input filename.
- `GET /api/tasks/{taskId}/result` downloads the MP4 only after successful completion.

### Workers
- `POST /api/workers/register` registers a worker.
- `POST /api/workers/{workerId}/heartbeat` records that the worker is alive.
- `POST /api/workers/{workerId}/tasks/next` lets an idle worker claim a queued task; an empty queue returns `204 No Content`.
- `GET /api/workers/{workerId}/tasks/{taskId}/input` streams input only to the worker that owns the running task.
- `PUT /api/workers/{workerId}/tasks/{taskId}/output` uploads the processed MP4 after checking task ownership.
- `POST /api/workers/{workerId}/tasks/{taskId}/complete` marks the assigned task completed.
- `POST /api/workers/{workerId}/tasks/{taskId}/fail` requeues failed work, or marks it `FAILED` after the third unsuccessful attempt.

Workers and the coordinator communicate over HTTP. They do not share a filesystem: each worker downloads its input into a local workspace and uploads its output to the coordinator.

## Fault tolerance

The coordinator checks worker heartbeats every 5 seconds. A worker that has not sent a heartbeat for 30 seconds is marked `OFFLINE`; its running tasks are returned to `QUEUED` so another worker can claim them. Each claim increments the attempt count, and after three unsuccessful attempts the task is marked `FAILED` rather than retrying forever.

Task claiming uses a PostgreSQL transaction with row locks and `SKIP LOCKED`, preventing two concurrent workers from claiming the same task. Output upload and completion both verify current task ownership, preventing a stale worker from publishing after reassignment.

## Automated verification

GitHub Actions starts PostgreSQL, applies the schema, runs the integration tests, builds the Docker image, and starts the complete Compose deployment. The deployment smoke test starts two workers, pauses the worker that claims a real FFmpeg job, waits for heartbeat-based recovery and reassignment, verifies the replacement worker completes the output, then resumes the original worker. Stale-worker output rejection after a replacement worker has claimed the task is covered by an integration test. The 10 integration tests cover database persistence, media processing, worker registration and assignment, concurrent task claims, retry limits, heartbeat recovery, stale-worker output rejection after reassignment, multipart uploads above Spring's default limit, and result API behavior.

## Fault-tolerance evaluation

The evaluation measures:
1. Recovery success rate.
2. Recovery time from failure detection to resumption/completion.
3. Reprocessing/lost-work overhead while preserving completed work.
4. Final-output correctness after failures, retries, and stale worker activity.

The automated CI fault-injection scenario provides a repeatable recovery demonstration: it pauses the worker after task claim, allows the coordinator heartbeat timeout to expire, verifies another worker completes the task, and checks the resulting MP4. For a full evaluation report, repeat this scenario across multiple trials and record each recovery duration and task attempt count.


### Recorded CI fault-injection results

Two end-to-end worker-failure trials have passed in GitHub Actions:

| CI run | Test input | Pause-to-replacement completion | Attempts | Output bytes | Result |
|---|---|---:|---:|---:|---|
| [#57](https://github.com/Chitesh-Jindal/fault-tolerant-distributed-task-execution/actions/runs/46485072761) | 20-second, 720p video | 39 seconds | 2 | 295,892 | PASS |
| [#63](https://github.com/Chitesh-Jindal/fault-tolerant-distributed-task-execution/actions/runs/46487539341) | 60-second, 1080p video | 47 seconds | 2 | 1,334,529 | PASS |

Both tasks reached `COMPLETED`, were processed by a replacement worker after the original worker was paused, and passed FFprobe video-stream validation. The observed result is 2 successful recoveries in 2 trials; this is useful functional evidence, but too small a sample for a statistically reliable recovery-success estimate or performance benchmark. The reported time is measured from pausing the worker until replacement completion, so it includes failure detection and reassignment.

### Known limitations

- Fault tolerance covers worker-process failures; the coordinator and PostgreSQL database are single instances and are not themselves replicated.
- A retry restarts the whole video task. Partial FFmpeg progress is not checkpointed.
- Worker endpoints are not authenticated, and the sample deployment is intended for local demonstration rather than production exposure.
- The coordinator verifies that uploaded output exists and is non-empty. FFprobe validation is performed by the CI fault-injection test, not as a mandatory server-side validation for every submitted task.
- Repeat the failure experiment more times before presenting statistical performance claims.
