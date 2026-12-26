# Distributed Password Search System (Java RMI)

## 1. Project Overview

This project implements a distributed MD5 password-search application using Java Remote Method Invocation (RMI). A client submits a target MD5 hash and password length. A coordinator divides the search space into partitions, assigns work to one or more RMI search servers, monitors execution, and combines the returned results.

Each search server processes its assigned range using multiple worker threads. The application supports configurable server addresses, timeouts, cancellation, reliability handling, and collection of performance measurements.

## 2. Main Features

- Distributed workload partitioning across one or two RMI search servers.
- Concurrent password searching using configurable worker threads.
- Java RMI communication between the coordinator and search servers.
- Server availability checks and heartbeat monitoring.
- Handling of remote communication failures and search timeouts.
- Distributed cancellation and cleanup when a search is interrupted or a match is found.
- Clear final statuses: `FOUND`, `EXHAUSTED`, and `INCOMPLETE`.
- CSV output and experiment scripts for performance evaluation.
- Test utilities for partitioning, enumeration order, cancellation, and reliability.

## 3. System Architecture

The application contains three main runtime components:

| Component | Responsibility |
|---|---|
| Client (`SearchClient`) | Accepts the target hash, password length, server count and thread count; displays the final result. |
| Coordinator (`Coordinator`) | Loads server configuration, partitions the search space, dispatches tasks, monitors servers, handles failures/timeouts, and collects results. |
| RMI Search Server (`RMISearchServer`) | Receives search tasks and performs the assigned search range using worker threads. |

The shared contract folder contains the RMI interface and data classes used by the client, coordinator and server.

## 4. Repository Structure

```text
 distributed-system-project-main/
 ├── README.md
 └── P1_Client_Coordinator_CLI/
     ├── 1_contract_shared/       # Shared RMI interface and data classes
     ├── 2_person1_client/        # SearchClient, Coordinator and client support classes
     ├── 2_person2_server/        # RMISearchServer and DummySearchServer
     ├── 3_test_tools/            # Reliability, cancellation, partition and order tests
     ├── 4_person4_performance/   # Experiment script and raw CSV results
     ├── servers.properties      # Server addresses and timeout settings
     ├── compile.bat              # Windows compilation script
     ├── compile.sh               # Linux/macOS compilation script
     ├── README_P1.txt            # Additional client/coordinator notes
     └── out/                     # Generated compiled classes (created during compilation)
```

## 5. Requirements

- Java Development Kit (JDK) 17 or newer.
- Windows, Linux or macOS.
- A terminal or command prompt.
- Network connectivity between machines for a multi-machine deployment.
- For multi-machine RMI, each machine must be able to reach the configured RMI registry and the server's advertised RMI address. Firewall rules must permit the required RMI traffic.

The project was developed and tested with JDK 24 in the project environment. Use a compatible JDK on the machines running the client and servers.

## 6. Compile the Project

Open a terminal and change to the application directory:

```bash
cd P1_Client_Coordinator_CLI
```

**Windows (PowerShell or Command Prompt):**

```powershell
.\compile.bat
```

**Linux/macOS:**

```bash
chmod +x compile.sh
./compile.sh
```

The scripts compile the shared contracts, client/coordinator, servers and test tools. Compiled `.class` files are placed in the `out` directory.

## 7. Configure the Servers

Edit `servers.properties` in `P1_Client_Coordinator_CLI` before starting the client.

Example default configuration for two servers on the same machine:

```properties
server.1=localhost:1099
server.2=localhost:1100

timeout.seconds=7200
ping.timeout.seconds=5
heartbeat.interval.seconds=2
heartbeat.max.failures=3
cancel.grace.seconds=10
```

| Property | Description |
|---|---|
| `server.1`, `server.2` | Hostname/IP address and registry port for each server. |
| `timeout.seconds` | Maximum search wait in seconds before the result is marked `INCOMPLETE`. |
| `ping.timeout.seconds` | Timeout for connection, ping and heartbeat responses. |
| `heartbeat.interval.seconds` | Interval between server heartbeat checks. |
| `heartbeat.max.failures` | Consecutive missed heartbeats before a server is considered lost. |
| `cancel.grace.seconds` | Maximum wait for cancellation acknowledgements and final counts. |

For a deployment across two physical machines, replace `localhost` with the reachable IP address of the relevant server machine. The server must advertise its reachable address when started; see the multi-machine example below.

## 8. Run the Application

Run all commands from `P1_Client_Coordinator_CLI` after compiling.

### 8.1 Start the RMI Search Servers

Start each server in a separate terminal window.

**Server 1 (registry port 1099):**

```bash
java -cp out RMISearchServer 1 1099
```

**Server 2 (registry port 1100):**

```bash
java -cp out RMISearchServer 2 1100
```

Wait until each terminal displays that its RMI Search Server is ready before starting the client.

For a two-machine deployment, start the server with its own reachable IP address. For example:

```bash
java -Djava.rmi.server.hostname=192.168.1.10 -cp out RMISearchServer 1 1099
```

Use the actual IP address of the machine hosting that server, and update the corresponding `server.N` entry in `servers.properties`. The example address above is illustrative only.

### 8.2 Run the Client

General command:

```bash
java -cp out SearchClient <md5-hash> <password-length> <servers> <threads-per-server> [options]
```

Arguments:

| Argument | Description |
|---|---|
| `md5-hash` | Target MD5 hash (32 hexadecimal characters). |
| `password-length` | Password length supported by the application (2–6). |
| `servers` | Number of selected servers (1 or 2). |
| `threads-per-server` | Worker threads per server (1–10). |

Example using two servers and four threads per server:

```bash
java -cp out SearchClient 9d64f0e38b080d131c1a27140df4e13b 4 2 4
```

The example hash corresponds to the four-character test password used during project verification. Run the servers before running the client.

### 8.3 Optional Client Arguments

| Option | Purpose |
|---|---|
| `--config <file>` | Use a server configuration file other than `servers.properties`. |
| `--timeout <seconds>` | Override the configured search timeout. |
| `--continue-if-unreachable` | Continue with reachable servers if a selected server is unavailable at startup. |
| `--csv <file>` | Append raw run results to a CSV file. |
| `--config-id <text>` | Add a configuration label (for example, A, B or C) to CSV output. |
| `--rep <n>` | Set the repetition number recorded in CSV output. |
| `--warmup` | Mark the run as a warm-up run in CSV output. |
| `--verbose` | Display coordinator events for troubleshooting. |

Example:

```bash
java -cp out SearchClient <md5-hash> 5 2 4 --verbose --csv results.csv --config-id B --rep 1
```

Press `Ctrl+C` in the client terminal to request cancellation of the active distributed search.

### 8.4 Client Exit Codes

| Exit code | Meaning |
|---:|---|
| `0` | `FOUND` – the password was found. |
| `1` | `EXHAUSTED` – the selected search space was completed without finding the password. |
| `2` | Invalid input or configuration. |
| `3` | `INCOMPLETE` – the search could not be completed because of a failure, timeout or interruption. |

**Important:** `INCOMPLETE` must not be interpreted as `EXHAUSTED` or as proof that the password does not exist. It means the search did not complete successfully.

## 9. Deployment Configurations

The project evaluates three deployment arrangements:

| Configuration | Deployment arrangement |
|---|---|
| A | One physical machine running the client, coordinator and one RMI search server. |
| B | One physical machine running the client, coordinator and two RMI search servers. |
| C | Two physical machines: Machine 1 runs the client, coordinator and Server 1; Machine 2 runs Server 2. |

For Configuration C, configure the RMI registry addresses using the actual IP addresses and ensure the machines can communicate over the selected network.

## 10. Reliability and Error Handling

The coordinator and client include mechanisms to avoid treating an interrupted search as a completed unsuccessful search.

- **Server unavailable at startup:** The coordinator detects when a selected server cannot be reached. By default, the search is not started and the result is `INCOMPLETE`.
- **Communication failure:** Remote communication errors are handled and the affected server is reported as unavailable or failed.
- **Heartbeat monitoring:** The coordinator periodically checks server availability and can detect repeated missed heartbeat responses.
- **Search timeout:** A configured or command-line timeout bounds how long the coordinator waits for the search.
- **Cancellation:** A client interruption or a completed search can trigger cancellation requests to active servers.
- **Cleanup:** The coordinator waits for cancellation acknowledgements and final server information within the configured grace period.

Final search statuses:

| Status | Meaning |
|---|---|
| `FOUND` | A matching password was found. |
| `EXHAUSTED` | The assigned search space was fully completed without a match. |
| `INCOMPLETE` | The search was interrupted or could not be completed reliably. |

## 11. Testing

Run the following commands from `P1_Client_Coordinator_CLI` after compilation. Tests that start their own mock RMI services should be run when their required ports are available.

```bash
java -cp out PartTest
java -cp out PartitionVerificationTest
java -cp out OrderTest
java -cp out ReliabilityTest
java -cp out CancellationTest
```

| Test utility | Purpose |
|---|---|
| `PartTest` | Checks partitioning behaviour. |
| `PartitionVerificationTest` | Verifies partition coverage, including uneven ranges and edge cases, to detect gaps or overlaps. |
| `OrderTest` | Checks password enumeration order against the expected test result. |
| `ReliabilityTest` | Verifies handling of an RMI server that is unavailable at startup. |
| `CancellationTest` | Uses mock servers to verify that a winning server causes the other active server to receive cancellation and stop. |
| `DummyServer` | Provides a test RMI server; supports optional delay and simulated crash arguments. |

To start a dummy server manually:

```bash
java -cp out DummyServer 1099
```

Its optional arguments include `--delay-us N` to add processing delay and `--crash-after-ms N` to simulate a server crash after the specified duration. Check the test tool source or run it without valid arguments for its usage message.

## 12. Performance Evaluation Files

The `4_person4_performance` folder contains the experiment automation script and raw CSV results for Configurations A, B and C.

- `run_experiments.sh` automates warm-up and repeated measured runs on Linux/macOS environments.
- `raw_A.csv`, `raw_B.csv` and `raw_C.csv` contain recorded experiment data.
- `analyzed_summary.csv` contains the analysed summary data.
- `graph_*.png` files contain execution-time, speedup and efficiency plots.
- `3_test_tools/analyze_results.py` provides result-analysis functionality.

Review the experiment script and its configuration variables before running it. The script starts client experiments and expects the required RMI servers to be running and correctly configured. It may append to the configured CSV output file, so back up existing results before rerunning experiments.

## 13. Hardware and Software Environment

The reported experimental environment includes the following machines:

| Specification | Machine 1 | Machine 2 |
|---|---|---|
| Processor | AMD Ryzen 5 7520U | Intel Core i5-1035G1 |
| Physical cores | 4 | 4 |
| Logical processors | 8 | 8 |
| Installed RAM | 16 GB | 20 GB |
| Host operating system | Windows 11 | Windows 11 |
| JDK | JDK 24 | JDK 24 |

For the virtualised setup on Machine 1:

- Hypervisor: Oracle VirtualBox.
- Guest operating system: Ubuntu Linux.
- Allocated virtual CPUs: 4.
- Allocated memory: 9,177 MB (approximately 9 GB).
- Network adapter for Configuration C: Bridged Adapter.
- Configuration C network: Wireless mobile hotspot (LAN).

## 14. Known Limitations

- Search performance depends on password length, thread count, processor capability, available memory and network conditions.
- RMI communication, task coordination and result collection add overhead compared with local execution.
- Servers sharing one physical host compete for that host's CPU and memory resources.
- Different physical machines may have different processing capabilities, affecting workload balance.
- If a server fails or the search is interrupted, the application may return `INCOMPLETE`; this is intentional to avoid presenting a partial search as a completed negative result.

## 15. Additional Information

For additional client/coordinator implementation notes, see `P1_Client_Coordinator_CLI/README_P1.txt`.
