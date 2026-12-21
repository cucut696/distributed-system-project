# Distributed System Project – Java RMI

## 1. Project Overview

This project implements a distributed password-searching application using Java Remote Method Invocation (RMI). The system distributes password-searching tasks across multiple remote servers, coordinated by a central coordinator.

The client submits an MD5 hash and password length to the coordinator. The coordinator divides the search space into smaller tasks and distributes them to the available servers. Each server performs its assigned search and returns its result to the coordinator.

## 2. Project Objectives

- Implement a distributed application using Java RMI.
- Divide password-searching tasks among multiple servers.
- Support concurrent execution using multiple threads.
- Coordinate task execution and collect results from remote servers.
- Handle server failures, communication errors and search timeouts.
- Evaluate the performance and overhead of distributed execution.

## 3. System Architecture

The system consists of three main components:

- **Client:** Accepts user input and displays the search results.
- **Coordinator:** Manages the search process, partitions the workload, communicates with servers and combines their results.
- **RMI Servers:** Execute assigned password-searching tasks concurrently and return their results.

## 4. Project Structure

The repository is organised into the following main folders:

| Folder / File | Description |
|---|---|
| `P1_Client_Coordinator_CLI/` | Client, coordinator, configuration and CLI implementation |
| `1_contract_shared/` | Shared RMI interfaces and data classes |
| `2_person1_client/` | Client and coordinator implementation |
| `2_person2_server/` | Server implementation |
| `3_test_tools/` | Dummy servers and testing utilities |
| `servers.properties` | Server addresses and timeout configurations |
| `compile.bat` | Windows compilation script |
| `compile.sh` | Linux/macOS compilation script |

## 5. Requirements and Prerequisites

- Java Development Kit (JDK) 17 or newer.
- Git.
- Visual Studio Code or another Java-compatible editor.
- Network connectivity between machines when deploying across multiple computers.

## 6. Compilation Instructions

Open a terminal in the `P1_Client_Coordinator_CLI` directory.

**Windows:**

```bash
compile.bat
```

**Linux/macOS:**

```bash
./compile.sh
```

Compiled class files are stored in the `out` directory.

## 7. Running the Application

Start the RMI server processes according to the selected deployment configuration.

Then run the client using:

```bash
java -cp out SearchClient <md5-hash> <password-length> <servers> <threads-per-server>
```

Example:

```bash
java -cp out SearchClient 77aaa4dcce557f10d97b3ed037de33fb 3 2 4
```

Additional options, configuration details and examples are available in `README_P1.txt`.

## 8. Testing and Reliability

The project includes tests for workload partitioning, search order and reliability.

Available tests include:

- `PartTest` – Checks workload partitioning.
- `PartitionVerificationTest` – Verifies partition coverage and prevents gaps or overlaps.
- `OrderTest` – Checks password enumeration order.
- `ReliabilityTest` – Tests handling of an unavailable RMI server during startup.

Additional reliability tests include:

- Server unavailable before search execution.
- Server failure during an active search.
- Search timeout and cancellation.
- Cancellation requests when the coordinator is interrupted.

The coordinator supports the following final search statuses:

| Status | Description |
|---|---|
| `FOUND` | The password was successfully found. |
| `EXHAUSTED` | All selected search ranges were completed without finding the password. |
| `INCOMPLETE` | The search could not be completed because of a failure, timeout or interruption. |

An incomplete search must not be reported as an unsuccessful password search.

## 9. Deployment Configurations

The project considers three deployment configurations:

- **Configuration A:** One machine running one RMI server.
- **Configuration B:** One machine running two RMI servers.
- **Configuration C:** Two networked physical machines, each running one RMI server.

The coordinator and client communicate with the servers through Java RMI. Server addresses and ports are configured through `servers.properties`.

## 10. Hardware and Software Specifications

Record the actual hardware and software environment used for each experiment.

| Specification | Configuration A | Configuration B | Configuration C |
|---|---|---|---|
| Number of physical machines | To be recorded | To be recorded | To be recorded |
| CPU model | To be recorded | To be recorded | To be recorded |
| CPU cores / logical processors | To be recorded | To be recorded | To be recorded |
| RAM | To be recorded | To be recorded | To be recorded |
| Operating system | To be recorded | To be recorded | To be recorded |
| Java / JDK version | To be recorded | To be recorded | To be recorded |
| Network connection | To be recorded | To be recorded | To be recorded |

## 11. Known Limitations

- Performance depends on the available hardware and network conditions.
- Remote communication introduces additional processing overhead.
- A failed server may cause the overall search to return `INCOMPLETE`.
- The final experimental results depend on the tested hardware and deployment configurations.

## 12. Additional Documentation

For detailed client and coordinator instructions, refer to:

- `P1_Client_Coordinator_CLI/README_P1.txt`

Further documentation for server implementation, testing and experimental evaluation should be added as the project is finalised.
