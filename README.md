# TremorMonitoring — IoT system for remote monitoring of Parkinson's tremor

Course project for *Internet of Things* (A.Y. 2024/25), University of Salento — team project (Piccinno, Festa).

An end-to-end IoT system that helps clinicians monitor, from a distance, the tremor of patients with Parkinson's disease who live at home. A smartwatch collects motion data, a **Raspberry Pi 5** acts as a gateway, and a set of **cloud microservices on AWS** analyses the data with a machine-learning model and shows the results to doctors.

## Architecture

```
Smartwatch (IMU)  ──BLE──▶  Raspberry Pi 5 gateway  ──HTTPS──▶  AWS API Gateway
 accelerometer,             BLE GATT server,                     ├─ Lambda functions
 gyroscope                  conversion to TSDF,                  ├─ S3 (sensor data and results,
                            upload                               │       presigned URLs)
                                                                 ├─ TremorAnalysis (Python/Flask, ML)
                                                                 ├─ UserService (Spring Boot, JWT)
                                                                 └─ Web dashboard (React + Vite)
```

1. **Smartwatch** — streams IMU snapshots (accelerometer and gyroscope) over **Bluetooth Low Energy**, in batches of 400 samples; it reconnects automatically and waits for each write acknowledgement before sending the next snapshot.
2. **Raspberry Pi 5 gateway** — a BLE GATT server (with an HTTP alternative) receives the batches, converts them to the **TSDF** format required for inference and uploads them to the cloud.
3. **Cloud (AWS)** — **API Gateway** routes requests and issues **presigned S3 URLs**; **S3** decouples data storage from inference; **Lambda** functions handle selected operations.
4. **TremorAnalysis** — downloads the data, preprocesses the signals, extracts tremor features with the **ParaDigMa** toolbox and classifies tremor and arm-at-rest periods with a pre-trained logistic regression model; results are uploaded back to S3.
5. **Web dashboard** — doctors manage patients and view tremor power, tremor probability and arm-at-rest charts over time.

All services are containerised with **Docker**.

## Components

| Folder | Description |
| --- | --- |
| `SmartWatchBLE/` | Android smartwatch app sending IMU data over BLE |
| `SmartWatchProject/` | Earlier smartwatch prototype |
| `RaspberryServer/` | Gateway: BLE GATT server, TSDF conversion, upload scripts |
| `CloudServer/` | Node.js receiving server used during development |
| `BackendML/` | TremorAnalysis microservice (Python, Flask, ParaDigMa) and full project documentation (Italian) |
| `UserService/` | Doctor and patient management, authentication and authorisation (Spring Boot, JWT) |
| `FrontEndFinal/` | Web dashboard for doctors (React + Vite, served by nginx) |
| `MockFrontend/` | Prototype frontend used for testing |

## Notes

The code was originally developed on GitLab, one repository per component, and is collected here in a single repository. Build outputs, dependencies and IDE files are not included. A detailed description of the system, in Italian, is in [`BackendML/README.md`](BackendML/README.md).
