# Installation and Setup

## Prerequisites

- Windows 10/11 (the current wrapper instructions use `mvnw.cmd`)
- JDK 25; the implementation environment reports Java 25.0.1 LTS
- Internet access on the first wrapper/build run to download Maven and dependencies

JavaFX 25 is compatible with JDK 25. The development environment also has a JavaFX 25.0.5 SDK; the Maven build resolves JavaFX native artifacts for its platform.

## Build and launch

From the project directory:

```powershell
.\mvnw.cmd test
.\mvnw.cmd javafx:run
```

The wrapper installs Maven for the project without requiring a system-wide Maven installation.
