package com.locklensai;

import com.locklensai.monitoring.JvmThreadMonitor;
import com.locklensai.presentation.DashboardView;
import com.locklensai.service.MonitoringService;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class LockLensApplication extends Application {
    private static final Logger logger = LoggerFactory.getLogger(LockLensApplication.class);

    private MonitoringService monitoringService;
    private DashboardView dashboard;

    @Override
    public void start(Stage stage) {
        stage.initStyle(StageStyle.UNDECORATED);
        stage.setResizable(true);
        dashboard = new DashboardView(stage);
        monitoringService = new MonitoringService(new JvmThreadMonitor());
        dashboard.bindTo(monitoringService);

        Scene scene = new Scene(dashboard, 1280, 760);
        scene.getStylesheets().add(
                getClass().getResource("/styles.css").toExternalForm());

        stage.setTitle("LockLens AI");
        stage.setMinWidth(760);
        stage.setMinHeight(520);
        stage.setScene(scene);
        stage.centerOnScreen();
        stage.show();

        monitoringService.start();
        logger.info("LockLens AI dashboard started; monitoring the current JVM.");
    }

    @Override
    public void stop() {
        if (monitoringService != null) {
            monitoringService.close();
        }
        if (dashboard != null) {
            dashboard.close();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
