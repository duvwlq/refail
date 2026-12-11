# Same reporter duplicate request validation

Date: 2026-12-09 (Asia/Seoul). This draft PR starts from public `main` `dc54e47d76e3c18fc0726796619ae47ff0f60051`. It adds a narrowly scoped test for two concurrent HTTP report requests from the same synthetic user against a new synthetic post. The existing public main already tests eight **different** concurrent reporters and reactors; this test covers the same reporter and target pair.

## Expected contract and evidence

- Both requests start behind a latch, using one JWT identity and the same post ID.
- One HTTP response is `200`, and the duplicate is `409` with the existing database unique constraint and handler.
- The final `reports` row count for that post is one, and the post's `report_count` is one. A rejected request must not leave a second aggregate increment.
- The test uses `MySqlCoreIntegrationTest`, Testcontainers MySQL 8.4, Flyway schema validation, Java 21, and synthetic data. It does not use the user's running database or existing Docker services.

Reproduce: `./gradlew test --tests 'com.fail.app.MySqlCoreIntegrationTest.sameReporterConcurrentHttpRequestsLeaveOneReportAndOneCounterOnMySql' --rerun-tasks` (Windows: `./gradlew.bat`). On Windows with Docker Desktop, `TESTCONTAINERS_HOST_OVERRIDE=127.0.0.1` may be required.

## Execution status

The isolated Windows run compiled main and test sources, then Testcontainers' JDBC connection to its new MySQL 8.4.8 container stalled before the test method executed. A thread dump placed MySQL Connector/J in `beforeHandshake` on a socket to the task-owned mapped port; the container reported ready and a separate PowerShell TCP probe received its greeting. The test run was interrupted after diagnosis; its two owned containers were removed by Testcontainers. No test pass is claimed from Windows.

A separate task-owned MySQL 8.4.8 container accepted a direct Connector/J 9.2.0 connection through a loopback-mapped port in 160 ms. This narrows the issue to the prior Testcontainers/JDBC startup path or an intermittent local condition; it does not prove the cause. On 2026-12-11, Docker Desktop's Linux daemon remained stopped (`docker info` could not open `dockerDesktopLinuxEngine`). Starting it could activate existing user services, so no Windows rerun was attempted. The next safe rerun, when the daemon is already available, is the single test command above with a bounded external timeout, thread dump at stall, and a task-owned container/port inventory. Compare the mapped port, MySQL greeting, driver handshake, and Testcontainers startup logs before changing application code.

Exact PR HEAD `f0874eee14611c62c2c765d7266aa354b551ad2c` passed [GitHub Actions run 48291271609](https://github.com/duvwlq/refail/actions/runs/48291271609): backend, frontend, browser E2E, and HTTPS smoke. This is Linux CI evidence, separate from the incomplete Windows run.

This PR does not add a new transaction algorithm or make a throughput/performance claim. Existing Refresh Token results belong to the already merged PR #1 and are not counted as new validation here.
