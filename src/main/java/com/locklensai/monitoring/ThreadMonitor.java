package com.locklensai.monitoring;

import com.locklensai.model.MonitoringSnapshot;

public interface ThreadMonitor {
    MonitoringSnapshot captureSnapshot();
}
