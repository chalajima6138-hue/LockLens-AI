package com.locklensai.presentation;

import com.locklensai.analysis.ResourceAllocationGraph;
import com.locklensai.analysis.ResourceAllocationGraph.AssignmentEdge;
import com.locklensai.analysis.ResourceAllocationGraph.NodeKey;
import com.locklensai.analysis.ResourceAllocationGraph.NodeType;
import com.locklensai.analysis.ResourceAllocationGraph.RequestEdge;
import com.locklensai.analysis.ResourceAllocationGraph.Resource;
import com.locklensai.model.MonitoringSnapshot;
import com.locklensai.model.ThreadSnapshot;
import com.locklensai.monitoring.JmxJvmMonitor;
import com.locklensai.monitoring.JvmThreadMonitor;
import com.locklensai.monitoring.ThreadMonitor;
import com.locklensai.persistence.AppDatabase;
import com.locklensai.reporting.PdfReportExporter;
import com.locklensai.service.AssistantContextFormatter;
import com.locklensai.service.MonitoringService;
import com.locklensai.service.OpenAiAssistantService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.File;
import java.io.IOException;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Group;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.concurrent.Task;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Rectangle;
import javafx.scene.transform.Scale;
import javafx.animation.PauseTransition;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class DashboardView extends BorderPane {
    private static final Logger logger = LoggerFactory.getLogger(DashboardView.class);
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter SESSION_TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private final Label totalValue = new Label("—");
    private final Label runningValue = new Label("—");
    private final Label blockedValue = new Label("—");
    private final Label waitingValue = new Label("—");
    private final Label deadlockedValue = new Label("—");
    private final Label activeApplicationsValue = new Label("—");
    private final Label monitoringStatusValue = new Label("STARTING");
    private final Label targetProcessValue = new Label("—");
    private final Label liveTotalValue = new Label("—");
    private final Label liveBlockedValue = new Label("—");
    private final Label liveWaitingValue = new Label("—");
    private final Label deadlockSummary = new Label("Waiting for the first JVM sample");
    private final VBox deadlockEvidence = new VBox(10);
    private final Label graphSummary = new Label("Waiting for the first JVM sample");
    private final Label graphModeLabel = new Label("Waiting for monitoring data");
    private final Label graphLegend = new Label();
    private final Label graphDetails = new Label(
            "Select a thread or resource node to inspect its observed relationships.");
    private final Label graphExplanation = new Label(
            "Requests and ownership are shown only when the JVM provides lock evidence.");
    private final Pane graphCanvas = new Pane();
    private final Group graphViewport = new Group();
    private final ScrollPane graphScroll = new ScrollPane(graphViewport);
    private final Scale graphZoom = new Scale(1, 1, 0, 0);
    private final ComboBox<String> graphHistoryChoice = new ComboBox<>();
    private final Button graphDemoButton = new Button("Play simulated 5-step demo");
    private final Button graphFocusButton = new Button("Focus confirmed cycle");
    private final Button graphLiveButton = new Button("Return to live snapshot");
    private final Button inspectGraphThreadButton = new Button("Open selected thread");
    private final Map<NodeKey, Node> graphNodeViews = new LinkedHashMap<>();
    private final Map<NodeKey, Point> graphNodePositions = new LinkedHashMap<>();
    private final Map<Long, ThreadSnapshot> graphThreadsById = new LinkedHashMap<>();
    private final Map<String, Resource> graphResourcesById = new LinkedHashMap<>();
    private final Label updatedAt = new Label("Waiting for first sample");
    private final Label activityUpdated = new Label("Waiting for first sample");
    private final Label monitoringStatus = new Label("Monitoring not started");
    private final Label scopeName = new Label("LockLens AI");
    private final Label scopeNote = new Label("Starting self-monitoring");
    private Label databaseSettingsStatus;
    private final Label pageTitle = new Label("Overview");
    private final Label pageSubtitle = new Label("Concurrency health and activity");
    private final ObservableList<String> events = FXCollections.observableArrayList();
    private final ObservableList<ThreadSnapshot> threadRows = FXCollections.observableArrayList();
    private final XYChart.Series<String, Number> threadSeries = new XYChart.Series<>();
    private final Map<String, Node> pages = new LinkedHashMap<>();
    private final Map<String, ToggleButton> navItems = new LinkedHashMap<>();
    private final StackPane contentPages = new StackPane();
    private final ToggleGroup navigation = new ToggleGroup();
    private final VBox sidebar = new VBox();
    private final ScrollPane sidebarScroll = new ScrollPane();
    private final Button monitorAction = new Button();
    private final Button liveMonitorAction = new Button("Start monitoring");
    private final Label jarSelectionInfo = new Label("No Java application selected");
    private final Label jarDropMessage = new Label("Drag and drop your Java JAR file here");
    private final ExecutorService jarValidator = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "locklens-jar-validator");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService aiExecutor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "locklens-ai-request");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService persistenceExecutor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "locklens-persistence");
        thread.setDaemon(true);
        return thread;
    });
    private final ListView<String> sessionHistory = new ListView<>();
    private final Label historyDetails = new Label("Select a saved session to view its latest snapshot.");
    private TableView<ThreadSnapshot> analysisTable;
    private Task<File> jarValidationTask;
    private Task<JmxJvmMonitor> jarLaunchTask;
    private File selectedJar;
    private MonitoringSnapshot latestSnapshot;
    private MonitoringSnapshot selectedHistoricalSnapshot;
    private MonitoringSnapshot selectedGraphHistorySnapshot;
    private MonitoringSnapshot graphSnapshot;
    private String graphHistoricalDescription;
    private ResourceAllocationGraph resourceAllocationGraph;
    private NodeKey selectedGraphNode;
    private PauseTransition graphDemoTransition;
    private int graphDemoStage;
    private boolean showingGraphDemo;
    private boolean graphHistorySelected;
    private boolean graphCycleFocused;
    private List<AppDatabase.MonitoringSessionRecord> recentSessionRecords = List.of();
    private MonitoringService monitoringService;
    private AppDatabase database;
    private volatile long databaseSessionId = -1;
    private final OpenAiAssistantService aiService = new OpenAiAssistantService();
    private final AssistantContextFormatter aiContextFormatter = new AssistantContextFormatter();
    private final List<OpenAiAssistantService.ConversationTurn> aiHistory = new ArrayList<>();
    private Task<String> activeAiTask;
    private Future<?> activeAiFuture;
    private String lastUserQuestion;
    private boolean wasDeadlocked;
    private boolean launchedTarget;
    private volatile boolean shuttingDown;
    private JmxJvmMonitor currentTargetMonitor;
    private String monitoredApplicationName = "LockLens AI";
    private long monitoredProcessId = ProcessHandle.current().pid();
    private boolean collapsed;
    private final Stage window;
    private double dragOffsetX;
    private double dragOffsetY;

    public DashboardView(Stage window) {
        this.window = window;
        setLeft(createSidebar());
        setCenter(createShell());
        getStyleClass().add("application");
    }

    public void bindTo(MonitoringService service) {
        monitoringService = service;
        try {
            database = new AppDatabase();
            updateDatabaseSettingsStatus();
            startDatabaseSession(monitoredApplicationName);
            refreshSessionHistory();
        } catch (Exception error) {
            database = null;
            databaseSessionId = -1;
            updateDatabaseSettingsStatus();
            addEvent("SQLite unavailable: " + error.getMessage());
        }
        service.setMonitoredSnapshotListener((source, snapshot) ->
                Platform.runLater(() -> {
                    if (service.isCurrentMonitor(source)) {
                        showSnapshot(snapshot);
                    }
                }));
        service.setMonitoredErrorListener((source, error) ->
                Platform.runLater(() -> handleMonitoringError(source, error)));
        monitoringStatus.setText("Starting self-monitoring");
        monitoringStatusValue.setText("STARTING");
        scopeName.setText(monitoredApplicationName);
        scopeNote.setText("Starting self-monitoring · PID " + monitoredProcessId);
        updateMonitorAction();
    }

    public void close() {
        shuttingDown = true;
        jarValidator.shutdownNow();
        aiExecutor.shutdownNow();
        if (database != null) {
            persistenceExecutor.execute(() -> {
                if (databaseSessionId >= 0) {
                    try {
                        database.endSession(databaseSessionId);
                        databaseSessionId = -1;
                    } catch (Exception error) {
                        logger.error("Unable to close the active monitoring session.", error);
                    }
                }
            });
        }

        persistenceExecutor.shutdown();
        try {
            if (!persistenceExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                persistenceExecutor.shutdownNow();
                logger.error("Timed out while waiting for monitoring data to persist.");
            }
        } catch (InterruptedException interrupted) {
            persistenceExecutor.shutdownNow();
            Thread.currentThread().interrupt();
            logger.error("Interrupted while waiting for monitoring data to persist.", interrupted);
        }
        if (database != null) {
            try {
                database.close();
            } catch (Exception error) {
                logger.error("Unable to close the monitoring database.", error);
            }
        }
    }

    private Node createSidebar() {
        sidebar.getStyleClass().add("sidebar");
        sidebar.setPadding(new Insets(22, 14, 18, 14));
        sidebar.setMinWidth(0);
        sidebar.setPrefWidth(224);

        HBox brand = new HBox(11);
        brand.setAlignment(Pos.CENTER_LEFT);
        Label brandMark = new Label("LL");
        brandMark.getStyleClass().add("brand-mark");
        VBox brandText = new VBox(1,
                label("LockLens", "brand-name"),
                label("AI CONSOLE", "brand-subtitle"));
        brand.getChildren().addAll(brandMark, brandText);

        VBox nav = new VBox(4);
        nav.getChildren().addAll(
                navItem("Overview"),
                navItem("Monitoring"),
                navItem("Threads"),
                navItem("Lock Analysis"),
                navItem("Deadlock Analysis"),
                navItem("AI Assistant"),
                navItem("Reports"),
                navItem("Settings"));

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);

        VBox scope = new VBox(7);
        scope.getStyleClass().add("sidebar-scope");
        scope.getChildren().addAll(
                label("MONITORING SCOPE", "sidebar-caption"),
                scopeName,
                scopeNote);

        Button collapse = new Button("Collapse");
        collapse.getStyleClass().add("collapse-button");
        collapse.setMaxWidth(Double.MAX_VALUE);
        collapse.setOnAction(event -> toggleSidebar(collapse));

        sidebar.getChildren().addAll(brand, separatorLabel("WORKSPACE"), nav,
                spacer, scope, collapse);
        sidebarScroll.setContent(sidebar);
        sidebarScroll.setFitToWidth(true);
        sidebarScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        sidebarScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        sidebarScroll.getStyleClass().add("sidebar-scroll");
        sidebarScroll.setPrefWidth(224);
        return sidebarScroll;
    }

    private ToggleButton navItem(String title) {
        ToggleButton item = new ToggleButton();
        item.setMaxWidth(Double.MAX_VALUE);
        item.getStyleClass().add("nav-item");
        item.setAlignment(Pos.CENTER_LEFT);
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("nav-label");
        item.setGraphic(titleLabel);
        item.setToggleGroup(navigation);
        item.setSelected(title.equals("Overview"));
        navItems.put(title, item);
        item.setOnAction(event -> showPage(title));
        return item;
    }

    private Label separatorLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("sidebar-caption");
        label.setPadding(new Insets(24, 8, 7, 8));
        return label;
    }

    private Node createShell() {
        VBox shell = new VBox();
        shell.getStyleClass().add("main-shell");

        HBox titleBar = createTitleBar();

        FlowPane topBar = new FlowPane(18, 8);
        topBar.getStyleClass().add("top-bar");
        topBar.setAlignment(Pos.CENTER_LEFT);
        topBar.setPadding(new Insets(18, 30, 16, 30));

        VBox heading = new VBox(2);
        pageTitle.getStyleClass().add("page-title");
        pageSubtitle.getStyleClass().add("page-subtitle");
        pageTitle.setWrapText(true);
        pageSubtitle.setWrapText(true);
        pageTitle.setMaxWidth(Double.MAX_VALUE);
        pageSubtitle.setMaxWidth(Double.MAX_VALUE);
        heading.getChildren().addAll(pageTitle, pageSubtitle);
        heading.setMinWidth(0);

        HBox status = new HBox(8);
        status.setAlignment(Pos.CENTER_LEFT);
        status.getStyleClass().add("top-status");
        Label statusDot = new Label("•");
        statusDot.getStyleClass().add("status-dot");
        monitoringStatus.getStyleClass().add("top-status-text");
        status.getChildren().addAll(statusDot, monitoringStatus);

        Button settings = new Button("Settings");
        settings.getStyleClass().add("top-button");
        settings.setOnAction(event -> showPage("Settings"));

        topBar.getChildren().addAll(heading, status, settings);

        pages.put("Overview", scrollablePage(createOverviewPage()));
        pages.put("Monitoring", scrollablePage(createLiveMonitoringPage()));
        pages.put("Threads", scrollablePage(createThreadAnalysisPage()));
        pages.put("Lock Analysis", scrollablePage(createLockGraphPage()));
        pages.put("Deadlock Analysis", scrollablePage(createDeadlockPage()));
        pages.put("AI Assistant", scrollablePage(createAiPage()));
        pages.put("Reports", scrollablePage(createReportsPage()));
        pages.put("Settings", scrollablePage(createSettingsPage()));

        contentPages.getChildren().addAll(pages.values());
        showOnly("Overview");

        StackPane contentWrapper = new StackPane(contentPages);
        contentWrapper.getStyleClass().add("content-wrapper");
        VBox.setVgrow(contentWrapper, Priority.ALWAYS);
        shell.getChildren().addAll(titleBar, topBar, contentWrapper);
        return shell;
    }

    private ScrollPane scrollablePage(Node page) {
        ScrollPane scrollPane = new ScrollPane(page);
        scrollPane.setFitToWidth(true);
        scrollPane.setFitToHeight(false);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scrollPane.getStyleClass().add("page-scroll");
        return scrollPane;
    }

    private HBox createTitleBar() {
        HBox titleBar = new HBox();
        titleBar.getStyleClass().add("window-title-bar");
        titleBar.setAlignment(Pos.CENTER_LEFT);
        titleBar.setPadding(new Insets(0, 8, 0, 14));

        Label title = new Label("LockLens AI");
        title.getStyleClass().add("window-title");
        Region dragArea = new Region();
        HBox.setHgrow(dragArea, Priority.ALWAYS);

        Button minimize = windowButton("—", "window-control");
        minimize.setAccessibleText("Minimize");
        minimize.setOnAction(event -> window.setIconified(true));

        Button maximize = windowButton("□", "window-control");
        maximize.setAccessibleText("Maximize or restore");
        maximize.setOnAction(event -> {
            window.setMaximized(!window.isMaximized());
            maximize.setText(window.isMaximized() ? "❐" : "□");
        });

        Button close = windowButton("×", "window-control", "window-close");
        close.setAccessibleText("Close");
        close.setOnAction(event -> window.close());

        titleBar.getChildren().addAll(title, dragArea, minimize, maximize, close);
        titleBar.setOnMousePressed(event -> {
            dragOffsetX = event.getScreenX() - window.getX();
            dragOffsetY = event.getScreenY() - window.getY();
        });
        titleBar.setOnMouseDragged(event -> {
            if (!window.isMaximized()) {
                window.setX(event.getScreenX() - dragOffsetX);
                window.setY(event.getScreenY() - dragOffsetY);
            }
        });
        titleBar.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2
                    && (event.getTarget() == title || event.getTarget() == titleBar)) {
                window.setMaximized(!window.isMaximized());
                maximize.setText(window.isMaximized() ? "❐" : "□");
            }
        });
        return titleBar;
    }

    private Button windowButton(String text, String... styles) {
        Button button = new Button(text);
        button.getStyleClass().addAll(styles);
        button.setMinSize(42, 32);
        button.setPrefSize(42, 32);
        return button;
    }

    private Node createOverviewPage() {
        VBox page = pageRoot();

        FlowPane hero = new FlowPane(20, 12);
        hero.getStyleClass().add("hero-card");
        hero.setAlignment(Pos.CENTER_LEFT);
        hero.setPadding(new Insets(22, 24, 22, 24));

        VBox heroText = new VBox(7,
                label("LOCAL JVM OBSERVABILITY", "hero-eyebrow"),
                label("Understand thread health without leaving your desktop.", "hero-title"),
                label("Live thread states and confirmed deadlocks, sampled from this JVM.", "hero-copy"));
        HBox.setHgrow(heroText, Priority.ALWAYS);

        VBox actions = new VBox(9);
        monitorAction.getStyleClass().add("primary-button");
        monitorAction.setOnAction(event -> toggleMonitoring());
        Button appButton = new Button("Select Java Application");
        appButton.getStyleClass().add("secondary-button");
        appButton.setOnAction(event -> chooseJar());
        actions.getChildren().addAll(monitorAction, appButton);
        hero.getChildren().addAll(heroText, actions);

        GridPane metrics = new GridPane();
        metrics.getStyleClass().add("metric-grid");
        metrics.setHgap(12);
        metrics.setVgap(12);
        List<Node> metricCards = List.of(
                metricCard("MONITORING STATUS", monitoringStatusValue, "Current-JVM monitor", "blue"),
                metricCard("ACTIVE APPLICATIONS", activeApplicationsValue, "Locally monitored JVM", "green"),
                metricCard("TOTAL THREADS", totalValue, "Latest JVM snapshot", "blue"),
                metricCard("RUNNING THREADS", runningValue, "Runnable JVM threads", "green"),
                metricCard("WAITING THREADS", waitingValue, "Waiting and timed waiting", "amber"),
                metricCard("BLOCKED THREADS", blockedValue, "Blocked on monitors", "purple"),
                metricCard("CONFIRMED DEADLOCKS", deadlockedValue, "Verified by ThreadMXBean", "red"),
                metricCard("MONITORED PROCESS PID", targetProcessValue,
                        "Verified local JVM process", "amber"));
        configureResponsiveGrid(metrics, metricCards, 4, 2, 900);

        GridPane lower = new GridPane();
        lower.setHgap(12);
        lower.setVgap(12);
        List<Node> overviewPanels = List.of(createThreadChart(), createActivityPanel());
        configureResponsiveGrid(lower, overviewPanels, 2, 1, 900);
        page.getChildren().addAll(hero, metrics, lower);
        return page;
    }

    private void configureResponsiveGrid(
            GridPane grid,
            List<Node> nodes,
            int maxColumns,
            int narrowColumns,
            double breakpoint) {
        Runnable configure = () -> {
            int columns = Math.min(
                    nodes.size(), grid.getWidth() >= breakpoint ? maxColumns : narrowColumns);
            configureGrid(grid, nodes, columns);
        };
        grid.widthProperty().addListener((observable, previous, width) -> configure.run());
        configure.run();
    }

    private void configureGrid(GridPane grid, List<Node> nodes, int columns) {
        grid.getChildren().clear();
        grid.getColumnConstraints().clear();
        for (int columnIndex = 0; columnIndex < columns; columnIndex++) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(100.0 / columns);
            column.setHgrow(Priority.ALWAYS);
            column.setMinWidth(0);
            grid.getColumnConstraints().add(column);
        }
        for (int index = 0; index < nodes.size(); index++) {
            Node node = nodes.get(index);
            node.setManaged(true);
            if (node instanceof Region region) {
                region.setMinWidth(0);
            }
            int column = index % columns;
            int row = index / columns;
            grid.add(node, column, row);
            GridPane.setHgrow(node, Priority.ALWAYS);
            GridPane.setFillWidth(node, true);
        }
    }

    private Node createLiveMonitoringPage() {
        VBox page = pageRoot();
        FlowPane controls = new FlowPane(10, 10);
        controls.setAlignment(Pos.CENTER_LEFT);
        TextField search = new TextField();
        search.setPromptText("Search name, ID, state, or lock");
        search.setPrefWidth(320);
        search.setMinWidth(180);
        search.setMaxWidth(420);
        FilteredList<ThreadSnapshot> filteredThreads = new FilteredList<>(threadRows, thread -> true);
        search.textProperty().addListener((observable, previous, query) -> {
            String normalized = query.trim().toLowerCase();
            filteredThreads.setPredicate(thread -> normalized.isEmpty()
                    || thread.threadName().toLowerCase().contains(normalized)
                    || Long.toString(thread.threadId()).contains(normalized)
                    || thread.state().toLowerCase().contains(normalized)
                    || (thread.lockName() != null
                            && thread.lockName().toLowerCase().contains(normalized))
                    || (thread.lockOwnerName() != null
                            && thread.lockOwnerName().toLowerCase().contains(normalized)));
        });
        Button refresh = new Button("Refresh now");
        refresh.getStyleClass().add("secondary-button");
        refresh.setOnAction(event -> {
            if (monitoringService != null) {
                monitoringService.refreshNow();
            }
        });
        liveMonitorAction.getStyleClass().add("primary-button");
        liveMonitorAction.setOnAction(event -> toggleMonitoring());
        controls.getChildren().addAll(search, refresh, liveMonitorAction);

        GridPane summary = new GridPane();
        summary.setHgap(12);
        summary.setVgap(12);
        List<Node> summaryCards = List.of(
                compactStat("Active threads", liveTotalValue),
                compactStat("Blocked", liveBlockedValue),
                compactStat("Waiting", liveWaitingValue),
                compactStat("Updated", updatedAt));
        configureResponsiveGrid(summary, summaryCards, 4, 2, 900);

        VBox tablePanel = new VBox(10);
        tablePanel.getStyleClass().add("panel");
        tablePanel.setPadding(new Insets(18));
        TableView<ThreadSnapshot> table = createThreadTable(filteredThreads);
        table.setPrefHeight(380);
        table.setMinHeight(220);
        tablePanel.getChildren().addAll(
                label("Threads in this JVM", "panel-title"),
                label("Names, states, lock waits, and owners from the latest sample", "panel-subtitle"),
                table);

        page.getChildren().addAll(sectionHeader("Monitoring",
                        "Thread-level details captured locally from ThreadMXBean"),
                createJarDropArea(), controls, summary, tablePanel);
        return page;
    }

    private Node createJarDropArea() {
        VBox dropArea = new VBox(8);
        dropArea.getStyleClass().addAll("jar-drop-area", "panel");
        dropArea.setAlignment(Pos.CENTER_LEFT);
        dropArea.setPadding(new Insets(16));
        jarDropMessage.getStyleClass().add("jar-drop-title");
        jarSelectionInfo.getStyleClass().add("jar-selection-info");
        jarSelectionInfo.setWrapText(true);
        jarSelectionInfo.setMaxWidth(Double.MAX_VALUE);
        Button browse = new Button("Browse for JAR");
        browse.getStyleClass().add("secondary-button");
        browse.setOnAction(event -> chooseJar());
        Button remove = new Button("Remove");
        remove.getStyleClass().add("secondary-button");
        remove.setOnAction(event -> clearSelectedJar());
        Button launch = new Button("Launch and monitor");
        launch.getStyleClass().add("primary-button");
        launch.setOnAction(event -> confirmAndLaunchSelectedJar());
        HBox fileActions = new HBox(8, browse, launch, remove);
        fileActions.setAlignment(Pos.CENTER_LEFT);
        Label launchNote = label(
                "Selecting a JAR does not run it. Launching requires confirmation and monitors "
                        + "the child JVM through its local JMX management interface.",
                "panel-subtitle");
        launchNote.setWrapText(true);
        dropArea.getChildren().addAll(jarDropMessage, jarSelectionInfo, fileActions, launchNote);
        dropArea.setOnDragOver(event -> acceptJarDrag(event, dropArea));
        dropArea.setOnDragExited(event -> dropArea.getStyleClass().remove("jar-drop-active"));
        dropArea.setOnDragDropped(event -> handleJarDrop(event, dropArea));
        return dropArea;
    }

    private void acceptJarDrag(javafx.scene.input.DragEvent event, Node dropArea) {
        Dragboard dragboard = event.getDragboard();
        if (dragboard.hasFiles() && dragboard.getFiles().stream()
                .anyMatch(file -> file.getName().toLowerCase().endsWith(".jar"))) {
            event.acceptTransferModes(TransferMode.COPY);
            if (!dropArea.getStyleClass().contains("jar-drop-active")) {
                dropArea.getStyleClass().add("jar-drop-active");
            }
        }
        event.consume();
    }

    private void handleJarDrop(DragEvent event, Node dropArea) {
        dropArea.getStyleClass().remove("jar-drop-active");
        List<File> files = event.getDragboard().getFiles();
        File jar = files.stream()
                .filter(file -> file.getName().toLowerCase().endsWith(".jar"))
                .findFirst()
                .orElse(null);
        if (jar != null) {
            validateJar(jar);
            event.setDropCompleted(true);
        } else {
            event.setDropCompleted(false);
            showInfo("Unsupported file", "Choose a Java archive",
                    "Only files with the .jar extension can be selected.");
        }
        event.consume();
    }

    private void chooseJar() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Select a Java application JAR");
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Java Archive (*.jar)", "*.jar"));
        File file = chooser.showOpenDialog(window);
        if (file != null) {
            validateJar(file);
        }
    }

    private void validateJar(File file) {
        if (jarValidationTask != null) {
            jarValidationTask.cancel();
        }
        jarSelectionInfo.setText("Validating " + file.getName() + "…");
        Task<File> validation = new Task<>() {
            @Override
            protected File call() throws IOException {
                if (!file.isFile() || !file.canRead() || file.length() == 0
                        || !file.getName().toLowerCase().endsWith(".jar")) {
                    throw new IOException("Choose a readable, non-empty .jar file.");
                }
                try (JarFile jar = new JarFile(file)) {
                    String mainClass = jar.getManifest() == null
                            ? null
                            : jar.getManifest().getMainAttributes()
                                    .getValue(Attributes.Name.MAIN_CLASS);
                    if (mainClass == null || mainClass.isBlank()) {
                        throw new IOException(
                                "The JAR manifest does not declare a Main-Class.");
                    }
                }
                return file;
            }
        };
        validation.setOnSucceeded(event -> {
            if (jarValidationTask != validation) {
                return;
            }
            selectedJar = validation.getValue();
            jarSelectionInfo.setText("Selected: " + selectedJar.getName()
                    + System.lineSeparator() + selectedJar.getAbsolutePath());
            addEvent("Java application JAR selected: " + selectedJar.getName());
        });
        validation.setOnFailed(event -> {
            if (jarValidationTask != validation || validation.isCancelled()) {
                return;
            }
            selectedJar = null;
            String message = validation.getException().getMessage();
            jarSelectionInfo.setText("No valid JAR selected");
            showInfo("Unable to select JAR", "The file could not be validated",
                    message == null ? "Check that the file is a readable Java application JAR."
                            : message);
        });
        jarValidationTask = validation;
        jarValidator.execute(validation);
    }

    private void clearSelectedJar() {
        if (jarValidationTask != null) {
            jarValidationTask.cancel();
            jarValidationTask = null;
        }
        if (jarLaunchTask != null) {
            jarLaunchTask.cancel();
            jarLaunchTask = null;
        }
        if (launchedTarget) {
            returnToSelfMonitoring("Target stopped by user");
        }
        selectedJar = null;
        jarSelectionInfo.setText("No Java application selected");
        updateMonitorAction();
    }

    private void startDatabaseSession(String applicationName) {
        if (database == null || shuttingDown) {
            return;
        }
        AppDatabase activeDatabase = database;
        persistenceExecutor.execute(() -> {
            try {
                if (databaseSessionId >= 0) {
                    activeDatabase.endSession(databaseSessionId);
                }
                databaseSessionId = activeDatabase.startSession(applicationName);
                refreshSessionHistory();
            } catch (Exception error) {
                Platform.runLater(() ->
                        addEvent("Unable to create database session: " + error.getMessage()));
            }
        });
    }

    private void saveSnapshot(MonitoringSnapshot snapshot) {
        if (database == null || shuttingDown) {
            return;
        }
        AppDatabase activeDatabase = database;
        persistenceExecutor.execute(() -> {
            long sessionId = databaseSessionId;
            if (sessionId < 0) {
                return;
            }
            try {
                activeDatabase.saveSnapshot(sessionId, snapshot);
            } catch (Exception error) {
                Platform.runLater(() ->
                        addEvent("Unable to save snapshot: " + error.getMessage()));
            }
        });
    }

    private void refreshSessionHistory() {
        if (database == null || shuttingDown) {
            return;
        }
        AppDatabase activeDatabase = database;
        persistenceExecutor.execute(() -> {
            try {
                List<AppDatabase.MonitoringSessionRecord> sessions =
                        activeDatabase.recentSessions(8);
                Platform.runLater(() -> {
                    if (shuttingDown) {
                        return;
                    }
                    recentSessionRecords = sessions;
                    graphHistoryChoice.getItems().setAll(sessions.stream()
                            .map(session -> session.applicationName()
                                    + " · " + (session.endedAt() == null
                                            ? "Active" : "Historical")
                                    + " · " + session.snapshotCount() + " snapshots"
                                    + " · " + SESSION_TIME_FORMAT.format(session.startedAt()))
                            .toList());
                    selectedHistoricalSnapshot = null;
                    historyDetails.setText(
                            "Select a saved session to view its latest snapshot.");
                    sessionHistory.getItems().setAll(sessions.stream()
                            .map(session -> session.applicationName()
                                    + " · " + (session.endedAt() == null
                                            ? "Active" : "Historical")
                                    + " · " + session.snapshotCount() + " snapshots"
                                    + " · " + SESSION_TIME_FORMAT.format(session.startedAt()))
                            .toList());
                });
            } catch (Exception error) {
                Platform.runLater(() ->
                        addEvent("Unable to load session history: " + error.getMessage()));
            }
        });
    }

    private void loadSelectedSession() {
        int selectedIndex = sessionHistory.getSelectionModel().getSelectedIndex();
        if (selectedIndex < 0 || selectedIndex >= recentSessionRecords.size()
                || database == null) {
            selectedHistoricalSnapshot = null;
            return;
        }
        AppDatabase.MonitoringSessionRecord session = recentSessionRecords.get(selectedIndex);
        selectedHistoricalSnapshot = null;
        historyDetails.setText("Loading the latest stored snapshot…");
        AppDatabase activeDatabase = database;
        persistenceExecutor.execute(() -> {
            try {
                var snapshot = activeDatabase.latestSnapshot(session.id());
                Platform.runLater(() -> {
                    if (shuttingDown || !isSelectedSession(session.id())) {
                        return;
                    }
                    if (snapshot.isEmpty()) {
                        historyDetails.setText("This session has no stored snapshots.");
                        return;
                    }
                    selectedHistoricalSnapshot = snapshot.get();
                    MonitoringSnapshot stored = snapshot.get();
                    String snapshotKind = session.endedAt() == null
                            ? "Active session snapshot" : "Historical snapshot";
                    historyDetails.setText(snapshotKind + " · "
                            + SESSION_TIME_FORMAT.format(stored.capturedAt())
                            + " · " + stored.totalThreads() + " threads"
                            + " · " + stored.deadlockedThreads()
                            + " confirmed deadlocked thread(s). Exports use this snapshot.");
                });
            } catch (Exception error) {
                Platform.runLater(() -> {
                    if (!shuttingDown && isSelectedSession(session.id())) {
                        historyDetails.setText(
                                "Unable to load this session's snapshot: " + error.getMessage());
                    }
                });
            }
        });
    }

    private boolean isSelectedSession(long sessionId) {
        int selectedIndex = sessionHistory.getSelectionModel().getSelectedIndex();
        return selectedIndex >= 0
                && selectedIndex < recentSessionRecords.size()
                && recentSessionRecords.get(selectedIndex).id() == sessionId;
    }

    private MonitoringSnapshot snapshotForReport() {
        return selectedHistoricalSnapshot == null
                ? latestSnapshot : selectedHistoricalSnapshot;
    }

    private void confirmAndLaunchSelectedJar() {
        if (selectedJar == null) {
            showInfo("No JAR selected",
                    "Choose a valid Java application",
                    "Browse for or drag in a readable JAR with a Main-Class before launching.");
            return;
        }
        Alert confirmation = new Alert(
                Alert.AlertType.CONFIRMATION,
                "Start " + selectedJar.getName() + " in a separate JVM?",
                ButtonType.OK,
                ButtonType.CANCEL);
        confirmation.setTitle("Confirm Java application launch");
        confirmation.setHeaderText("Launch and monitor this application");
        if (confirmation.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return;
        }

        if (jarLaunchTask != null) {
            jarLaunchTask.cancel();
        }
        jarSelectionInfo.setText("Launching " + selectedJar.getName() + "…");
        Task<JmxJvmMonitor> launchTask = new Task<>() {
            @Override
            protected JmxJvmMonitor call() throws Exception {
                return JmxJvmMonitor.launch(selectedJar);
            }
        };
        launchTask.setOnSucceeded(event -> {
            JmxJvmMonitor monitor = launchTask.getValue();
            monitoringService.pause();
            monitoringService.setMonitor(monitor);
            currentTargetMonitor = monitor;
            latestSnapshot = null;
            selectedHistoricalSnapshot = null;
            monitoredApplicationName = monitor.applicationName();
            monitoredProcessId = monitor.processId();
            launchedTarget = true;
            clearLiveMeasurements();
            scopeName.setText(monitoredApplicationName);
            scopeNote.setText("External JVM · PID " + monitoredProcessId);
            targetProcessValue.setText(Long.toString(monitoredProcessId));
            monitoringStatus.setText("Live · " + monitoredApplicationName);
            monitoringStatusValue.setText("LIVE");
            activeApplicationsValue.setText("1");
            monitoringStatus.getStyleClass().setAll("top-status-text", "status-ok");
            startDatabaseSession(monitoredApplicationName);
            monitoringService.start();
            jarSelectionInfo.setText("Monitoring: " + selectedJar.getName()
                    + System.lineSeparator() + selectedJar.getAbsolutePath());
            addEvent("Connected to " + selectedJar.getName()
                    + " · PID " + monitoredProcessId
                    + " · initial snapshot verified");
            monitor.onExit(() -> Platform.runLater(() ->
                    handleTargetExit(monitor, "Target process exited")));
            updateMonitorAction();
        });
        launchTask.setOnFailed(event -> {
            Throwable error = launchTask.getException();
            monitoringService.pause();
            monitoringStatus.setText("Launch failed");
            monitoringStatus.getStyleClass().setAll("top-status-text", "status-error");
            String message = error == null ? "The Java application could not be started."
                    : error.getMessage();
            showInfo("Unable to launch JAR",
                    "The application was not monitored",
                    message == null ? "Check the JAR and Java runtime, then try again."
                            : message);
        });
        jarLaunchTask = launchTask;
        jarValidator.execute(launchTask);
    }

    private Node createThreadAnalysisPage() {
        VBox page = pageRoot();
        TableView<ThreadSnapshot> table = createThreadTable(threadRows);
        analysisTable = table;
        VBox detail = new VBox(10);
        detail.getStyleClass().add("panel");
        detail.setPadding(new Insets(18));
        Label name = label("Select a thread", "panel-title");
        Label state = label("Thread details appear when a row is selected.", "panel-subtitle");
        Label lock = label("Lock: —", "settings-line");
        Label owner = label("Lock owner: —", "settings-line");
        TextArea stack = new TextArea();
        stack.setEditable(false);
        stack.setWrapText(false);
        stack.setPrefRowCount(12);
        stack.setPromptText("Stack trace");
        stack.getStyleClass().add("read-only-area");
        VBox.setVgrow(stack, Priority.ALWAYS);
        table.getSelectionModel().selectedItemProperty().addListener((observable, previous, selected) -> {
            if (selected == null) {
                name.setText("Select a thread");
                state.setText("Thread details appear when a row is selected.");
                lock.setText("Lock: —");
                owner.setText("Lock owner: —");
                stack.clear();
                return;
            }
            name.setText(selected.threadName() + "  ·  #" + selected.threadId());
            state.setText(selected.state());
            lock.setText("Lock: " + displayValue(selected.lockName()));
            owner.setText(selected.lockOwnerId() < 0
                    ? "Lock owner: —"
                    : "Lock owner: " + selected.lockOwnerName() + "  ·  #" + selected.lockOwnerId());
            stack.setText(String.join(System.lineSeparator(), selected.stackTrace()));
        });
        detail.getChildren().addAll(name, state, lock, owner, new Separator(), stack);

        GridPane layout = new GridPane();
        layout.setHgap(14);
        layout.setVgap(14);
        table.setPrefHeight(380);
        configureResponsiveGrid(layout, List.of(table, detail), 2, 1, 1050);

        page.getChildren().addAll(
                sectionHeader("Threads", "Select a thread to inspect its lock and stack evidence"),
                layout);
        return page;
    }

    private Node createDeadlockPage() {
        VBox page = pageRoot();
        VBox evidence = new VBox(10);
        evidence.getStyleClass().add("panel");
        evidence.setPadding(new Insets(18));
        deadlockSummary.getStyleClass().add("panel-subtitle");
        evidence.getChildren().addAll(
                label("Confirmed deadlock evidence", "panel-title"),
                deadlockSummary,
                deadlockEvidence);
        deadlockEvidence.getChildren().setAll(
                label("No sample has been captured yet.", "empty-copy"));
        page.getChildren().addAll(
                sectionHeader("Deadlock Analysis",
                        "Confirmed cycles are reported by ThreadMXBean; potential risks are not inferred."),
                evidence,
                emptyPanel("Potential deadlock risks are not measured",
                        "Lock-order risk analysis is not implemented. This page reports only deadlocks "
                                + "confirmed by the JVM and does not treat ordinary waiting as a deadlock."));
        return page;
    }

    private TableView<ThreadSnapshot> createThreadTable(
            ObservableList<ThreadSnapshot> source) {
        TableView<ThreadSnapshot> table = new TableView<>(source);
        table.getStyleClass().add("thread-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(label("No thread sample available yet", "empty-copy"));
        table.setMinHeight(160);
        table.setPrefHeight(300);

        TableColumn<ThreadSnapshot, String> id = new TableColumn<>("ID");
        id.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(Long.toString(cell.getValue().threadId())));
        TableColumn<ThreadSnapshot, String> name = new TableColumn<>("Thread");
        name.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(cell.getValue().threadName()));
        TableColumn<ThreadSnapshot, String> state = new TableColumn<>("State");
        state.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(cell.getValue().state()));
        TableColumn<ThreadSnapshot, String> lock = new TableColumn<>("Waiting on");
        lock.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(displayValue(cell.getValue().lockName())));
        table.getColumns().add(id);
        table.getColumns().add(name);
        table.getColumns().add(state);
        table.getColumns().add(lock);
        return table;
    }

    private Node createThreadChart() {
        VBox panel = new VBox(6);
        panel.getStyleClass().add("panel");
        panel.setPadding(new Insets(18));

        CategoryAxis xAxis = new CategoryAxis();
        NumberAxis yAxis = new NumberAxis();
        yAxis.setForceZeroInRange(true);
        BarChart<String, Number> chart = new BarChart<>(xAxis, yAxis);
        chart.setLegendVisible(false);
        chart.setAnimated(false);
        chart.setCategoryGap(28);
        chart.setMinHeight(250);
        chart.setPrefHeight(320);
        chart.setMaxHeight(Double.MAX_VALUE);
        chart.widthProperty().addListener((observable, previous, width) ->
                chart.setPrefHeight(Math.max(260, Math.min(420, width.doubleValue() * 0.55))));
        chart.getData().add(threadSeries);

        panel.getChildren().addAll(
                label("Thread state distribution", "panel-title"),
                label("Current JVM snapshot", "panel-subtitle"),
                chart);
        panel.setMinWidth(0);
        VBox.setVgrow(chart, Priority.ALWAYS);
        return panel;
    }

    private Node createActivityPanel() {
        VBox panel = new VBox(8);
        panel.getStyleClass().add("panel");
        panel.setPadding(new Insets(18));
        ListView<String> list = new ListView<>(events);
        list.getStyleClass().add("event-list");
        list.setPlaceholder(new Label("No session activity yet"));
        list.setPrefHeight(320);
        list.setMinHeight(220);
        VBox.setVgrow(list, Priority.ALWAYS);
        panel.setMinWidth(0);
        panel.getChildren().addAll(
                label("Recent activity", "panel-title"),
                activityUpdated,
                new Separator(),
                list);
        return panel;
    }

    private Node createLockGraphPage() {
        VBox page = pageRoot();
        FlowPane controls = new FlowPane(8, 8);
        controls.setAlignment(Pos.CENTER_LEFT);
        graphHistoryChoice.setPromptText("Select historical session");
        graphHistoryChoice.setPrefWidth(245);
        graphHistoryChoice.setOnAction(event -> {
            int index = graphHistoryChoice.getSelectionModel().getSelectedIndex();
            if (index >= 0) {
                loadGraphHistory(index);
            }
        });
        graphLiveButton.getStyleClass().add("secondary-button");
        graphLiveButton.setOnAction(event -> returnGraphToLive());
        graphFocusButton.getStyleClass().add("secondary-button");
        graphFocusButton.setDisable(true);
        graphFocusButton.setOnAction(event -> focusConfirmedCycle());
        graphDemoButton.getStyleClass().add("secondary-button");
        graphDemoButton.setOnAction(event -> toggleGraphDemo());
        Button zoomIn = new Button("Zoom in");
        zoomIn.getStyleClass().add("secondary-button");
        zoomIn.setOnAction(event -> setGraphZoom(graphZoom.getX() + 0.2));
        Button zoomOut = new Button("Zoom out");
        zoomOut.getStyleClass().add("secondary-button");
        zoomOut.setOnAction(event -> setGraphZoom(graphZoom.getX() - 0.2));
        Button reset = new Button("Reset view");
        reset.getStyleClass().add("secondary-button");
        reset.setOnAction(event -> resetGraphView());
        controls.getChildren().addAll(
                graphHistoryChoice, graphLiveButton, graphFocusButton,
                graphDemoButton, zoomIn, zoomOut, reset);

        graphModeLabel.getStyleClass().add("rag-mode");
        graphSummary.getStyleClass().add("panel-subtitle");
        graphLegend.getStyleClass().add("rag-legend");
        graphLegend.setWrapText(true);
        graphLegend.setText("THREAD circle  ·  LOCK rectangle + dot (one observed instance)  ·  "
                + "orange → request  ·  green → assignment  ·  red → confirmed deadlock");
        graphScroll.setPannable(true);
        graphScroll.setFitToWidth(false);
        graphScroll.setFitToHeight(false);
        graphScroll.setMinHeight(470);
        graphScroll.setPrefHeight(600);
        graphScroll.getStyleClass().add("rag-scroll");
        graphCanvas.setPrefSize(1000, 720);
        graphViewport.getChildren().add(graphCanvas);
        graphViewport.getTransforms().add(graphZoom);

        VBox graphPanel = new VBox(10);
        graphPanel.getStyleClass().add("panel");
        graphPanel.setPadding(new Insets(14));
        VBox.setVgrow(graphScroll, Priority.ALWAYS);
        graphPanel.getChildren().addAll(
                label("Resource Allocation Graph", "panel-title"),
                graphModeLabel,
                graphSummary,
                graphLegend,
                graphScroll);

        graphDetails.setWrapText(true);
        graphDetails.getStyleClass().add("rag-details");
        graphExplanation.setWrapText(true);
        graphExplanation.getStyleClass().add("rag-explanation");
        inspectGraphThreadButton.getStyleClass().add("secondary-button");
        inspectGraphThreadButton.setDisable(true);
        inspectGraphThreadButton.setOnAction(event -> {
            if (!showingGraphDemo && selectedGraphNode != null
                    && selectedGraphNode.type() == NodeType.THREAD) {
                try {
                    selectThread(Long.parseLong(selectedGraphNode.id()));
                } catch (NumberFormatException ignored) {
                    graphDetails.setText("The selected thread identifier is unavailable.");
                }
            }
        });
        VBox detailsPanel = new VBox(12);
        detailsPanel.getStyleClass().add("panel");
        detailsPanel.setPadding(new Insets(18));
        detailsPanel.getChildren().addAll(
                label("Selected relationship", "panel-title"),
                graphDetails,
                new Separator(),
                label("Deadlock explanation", "panel-title"),
                graphExplanation,
                inspectGraphThreadButton);
        GridPane layout = new GridPane();
        layout.setHgap(12);
        layout.setVgap(12);
        configureResponsiveGrid(layout, List.of(graphPanel, detailsPanel), 2, 1, 1200);
        page.getChildren().addAll(
                sectionHeader("Lock Analysis",
                        "A live or historical RAG from observed JVM lock ownership and requests."),
                controls,
                layout);
        graphCanvas.getChildren().clear();
        graphCanvas.getChildren().add(label(
                "Waiting for a monitoring snapshot.", "empty-copy"));
        return page;
    }

    private void updateLockGraph(MonitoringSnapshot snapshot) {
        if (showingGraphDemo || graphHistorySelected) {
            return;
        }
        showResourceGraph(snapshot, "Live · " + monitoredApplicationName, false);
    }

    private void showResourceGraph(
            MonitoringSnapshot snapshot, String sourceDescription, boolean simulated) {
        graphSnapshot = snapshot;
        ResourceAllocationGraph nextGraph = ResourceAllocationGraph.fromSnapshot(snapshot);
        boolean changed = !sameGraphStructure(nextGraph, resourceAllocationGraph);
        boolean sourceChanged = !graphModeLabel.getText().equals(sourceDescription);
        resourceAllocationGraph = nextGraph;
        graphModeLabel.setText(simulated
                ? "SIMULATED DEMONSTRATION · not live monitoring · not stored"
                : sourceDescription);
        graphLegend.setText(simulated
                ? "SIMULATED thread/resource nodes  ·  orange → request  ·  green → assignment  ·  "
                        + "red → simulated deadlock cycle"
                : "THREAD circle  ·  LOCK rectangle + dot (one observed instance)  ·  "
                        + "orange → request  ·  green → assignment  ·  red → ThreadMXBean-confirmed deadlock");
        graphSummary.setText(graphSummaryFor(nextGraph, snapshot));
        graphFocusButton.setDisable(nextGraph.confirmedCycle().isEmpty() || simulated);
        if (changed || sourceChanged) {
            if (selectedGraphNode != null
                    && !containsGraphNode(nextGraph, selectedGraphNode)) {
                selectedGraphNode = null;
            }
            renderResourceGraph();
        } else {
            indexGraphData(nextGraph);
            if (selectedGraphNode != null) {
                updateGraphNodeDetails(selectedGraphNode);
            }
        }
        updateGraphExplanation();
    }

    private String graphSummaryFor(
            ResourceAllocationGraph graph, MonitoringSnapshot snapshot) {
        String timestamp = TIME_FORMAT.format(snapshot.capturedAt());
        if (graph.threads().isEmpty() && graph.resources().isEmpty()) {
            return "No lock ownership or request details were available · " + timestamp;
        }
        String deadlockCount = showingGraphDemo
                ? graph.confirmedDeadlockedThreadIds().size() + " simulated deadlocked thread(s)"
                : graph.confirmedDeadlockedThreadIds().size()
                        + " ThreadMXBean-confirmed deadlocked thread(s)";
        String summary = graph.requests().size() + " request(s) · "
                + graph.assignments().size() + " assignment(s) · "
                + deadlockCount + " · " + timestamp;
        if (!graph.possibleCycle().isEmpty()) {
            summary += " · possible cycle (not confirmed)";
        }
        if (graph.omittedResourceCount() > 0) {
            summary += " · " + graph.omittedResourceCount()
                    + " additional lock instance(s) omitted for readability";
        }
        return summary;
    }

    private boolean containsGraphNode(ResourceAllocationGraph graph, NodeKey key) {
        if (key.type() == NodeType.THREAD) {
            return graph.threads().stream()
                    .anyMatch(thread -> Long.toString(thread.threadId()).equals(key.id()));
        }
        return graph.resources().stream().anyMatch(resource -> resource.id().equals(key.id()));
    }

    private boolean sameGraphStructure(
            ResourceAllocationGraph next, ResourceAllocationGraph current) {
        if (current == null
                || !next.resources().equals(current.resources())
                || !next.requests().equals(current.requests())
                || !next.assignments().equals(current.assignments())
                || !next.confirmedDeadlockedThreadIds()
                        .equals(current.confirmedDeadlockedThreadIds())
                || !next.confirmedCycle().equals(current.confirmedCycle())
                || !next.possibleCycle().equals(current.possibleCycle())
                || next.omittedResourceCount() != current.omittedResourceCount()
                || next.threads().size() != current.threads().size()) {
            return false;
        }
        Map<Long, ThreadSnapshot> currentThreads = new LinkedHashMap<>();
        current.threads().forEach(thread -> currentThreads.put(thread.threadId(), thread));
        return next.threads().stream().allMatch(thread -> {
            ThreadSnapshot previous = currentThreads.get(thread.threadId());
            return previous != null
                    && previous.threadName().equals(thread.threadName())
                    && previous.state().equals(thread.state())
                    && java.util.Objects.equals(previous.lockName(), thread.lockName())
                    && previous.lockOwnerId() == thread.lockOwnerId()
                    && previous.ownedLocks().equals(thread.ownedLocks());
        });
    }

    private void indexGraphData(ResourceAllocationGraph graph) {
        graphThreadsById.clear();
        graphResourcesById.clear();
        graph.threads().forEach(thread ->
                graphThreadsById.put(thread.threadId(), thread));
        graph.resources().forEach(resource ->
                graphResourcesById.put(resource.id(), resource));
    }

    private void renderResourceGraph() {
        graphCanvas.getChildren().clear();
        graphNodeViews.clear();
        graphNodePositions.clear();
        if (resourceAllocationGraph == null) {
            return;
        }
        indexGraphData(resourceAllocationGraph);

        List<NodeKey> nodeKeys = graphVisibleNodes();
        if (nodeKeys.isEmpty()) {
            graphCanvas.setPrefSize(1000, 600);
            Label empty = label(
                    "No lock ownership or active lock request was available in this snapshot.",
                    "empty-copy");
            empty.setLayoutX(200);
            empty.setLayoutY(260);
            empty.setMaxWidth(580);
            graphCanvas.getChildren().add(empty);
            showNoGraphSelection();
            return;
        }

        double radiusX = Math.max(290, nodeKeys.size() * 35);
        double radiusY = Math.max(140, nodeKeys.size() * 17);
        double centerX = radiusX + 100;
        double centerY = radiusY + 100;
        double width = centerX * 2;
        double height = centerY * 2;
        graphCanvas.setMinSize(width, height);
        graphCanvas.setPrefSize(width, height);
        for (int index = 0; index < nodeKeys.size(); index++) {
            double angle = -Math.PI / 2 + 2 * Math.PI * index / nodeKeys.size();
            graphNodePositions.put(nodeKeys.get(index), new Point(
                    centerX + radiusX * Math.cos(angle),
                    centerY + radiusY * Math.sin(angle)));
        }

        for (RequestEdge request : resourceAllocationGraph.requests()) {
            NodeKey threadKey = NodeKey.thread(request.threadId());
            NodeKey resourceKey = NodeKey.resource(request.resourceId());
            if (graphNodePositions.containsKey(threadKey)
                    && graphNodePositions.containsKey(resourceKey)) {
                drawGraphArrow(threadKey, resourceKey, true);
            }
        }
        for (AssignmentEdge assignment : resourceAllocationGraph.assignments()) {
            NodeKey resourceKey = NodeKey.resource(assignment.resourceId());
            NodeKey threadKey = NodeKey.thread(assignment.threadId());
            if (graphNodePositions.containsKey(resourceKey)
                    && graphNodePositions.containsKey(threadKey)) {
                drawGraphArrow(resourceKey, threadKey, false);
            }
        }
        for (NodeKey key : nodeKeys) {
            Node node = key.type() == NodeType.THREAD
                    ? createThreadGraphNode(graphThreadsById.get(Long.parseLong(key.id())))
                    : createResourceGraphNode(graphResourcesById.get(key.id()));
            Point position = graphNodePositions.get(key);
            node.setLayoutX(position.x() - node.prefWidth(-1) / 2);
            node.setLayoutY(position.y() - node.prefHeight(-1) / 2);
            graphNodeViews.put(key, node);
            graphCanvas.getChildren().add(node);
        }
        graphScroll.setHvalue(0.5);
        graphScroll.setVvalue(0.5);
        if (selectedGraphNode == null) {
            showNoGraphSelection();
        } else {
            updateGraphNodeDetails(selectedGraphNode);
        }
    }

    private List<NodeKey> graphVisibleNodes() {
        Set<NodeKey> available = new LinkedHashSet<>();
        if (graphCycleFocused && !resourceAllocationGraph.confirmedCycle().isEmpty()) {
            available.addAll(resourceAllocationGraph.confirmedCycle());
            return List.copyOf(available);
        }
        if (!resourceAllocationGraph.confirmedCycle().isEmpty()) {
            available.addAll(resourceAllocationGraph.confirmedCycle());
        }
        resourceAllocationGraph.threads().stream()
                .map(thread -> NodeKey.thread(thread.threadId()))
                .sorted((left, right) -> left.id().compareTo(right.id()))
                .forEach(available::add);
        resourceAllocationGraph.resources().stream()
                .map(resource -> NodeKey.resource(resource.id()))
                .sorted((left, right) -> left.id().compareTo(right.id()))
                .forEach(available::add);
        return List.copyOf(available);
    }

    private Node createThreadGraphNode(ThreadSnapshot thread) {
        NodeKey key = NodeKey.thread(thread.threadId());
        boolean deadlocked =
                resourceAllocationGraph.confirmedDeadlockedThreadIds().contains(thread.threadId());
        Circle circle = new Circle(64);
        circle.setFill(Color.web(deadlocked ? "#fff0f0" : "#eef3ff"));
        circle.setStroke(Color.web(deadlocked ? "#d94b4b" : "#5476c8"));
        circle.setStrokeWidth(deadlocked ? 3 : 2);
        Label name = label(thread.threadName(), "rag-node-name");
        name.setAlignment(Pos.CENTER);
        name.setMaxWidth(108);
        VBox content = new VBox(3,
                label("THREAD", "rag-node-kind"),
                label("T" + thread.threadId(), "rag-node-id"),
                name,
                label(thread.state(), "rag-node-state"));
        content.setAlignment(Pos.CENTER);
        content.setMaxWidth(112);
        StackPane node = new StackPane(circle, content);
        node.setPrefSize(138, 138);
        node.setMinSize(138, 138);
        node.setMaxSize(138, 138);
        node.setAccessibleRole(javafx.scene.AccessibleRole.BUTTON);
        node.setAccessibleText("Thread " + thread.threadName() + ", id "
                + thread.threadId() + ", state " + thread.state()
                + (deadlocked ? ", confirmed deadlock participant" : ""));
        node.setOnMouseClicked(event -> selectGraphNode(key));
        return node;
    }

    private Node createResourceGraphNode(Resource resource) {
        NodeKey key = NodeKey.resource(resource.id());
        boolean cycleResource = resourceAllocationGraph.confirmedCycle().contains(key);
        Rectangle rectangle = new Rectangle(188, 104);
        rectangle.setArcWidth(18);
        rectangle.setArcHeight(18);
        rectangle.setFill(Color.web(cycleResource ? "#fff1ef" : "#fff7e6"));
        rectangle.setStroke(Color.web(cycleResource ? "#d94b4b" : "#d59a34"));
        rectangle.setStrokeWidth(cycleResource ? 3 : 2);
        Label name = label(resource.displayName(), "rag-node-name");
        name.setAlignment(Pos.CENTER);
        name.setMaxWidth(165);
        Circle instanceDot = new Circle(5, Color.web("#c88a24"));
        Label instance = label(resource.instanceCount() == 1
                ? "1 observed instance" : "instance count unavailable", "rag-node-state");
        HBox instanceInfo = new HBox(6, instanceDot, instance);
        instanceInfo.setAlignment(Pos.CENTER);
        instanceInfo.setVisible(resource.instanceCount() > 0);
        instanceInfo.setManaged(resource.instanceCount() > 0);
        VBox content = new VBox(4,
                label("LOCK RESOURCE", "rag-node-kind"),
                name,
                instanceInfo);
        content.setAlignment(Pos.CENTER);
        content.setMaxWidth(166);
        StackPane node = new StackPane(rectangle, content);
        node.setPrefSize(196, 112);
        node.setMinSize(196, 112);
        node.setMaxSize(196, 112);
        node.setAccessibleRole(javafx.scene.AccessibleRole.BUTTON);
        node.setAccessibleText("Lock resource " + resource.displayName()
                + (resource.instanceCount() == 1 ? ", one observed instance" : ""));
        node.setOnMouseClicked(event -> selectGraphNode(key));
        return node;
    }

    private void drawGraphArrow(NodeKey from, NodeKey to, boolean request) {
        Point startCenter = graphNodePositions.get(from);
        Point endCenter = graphNodePositions.get(to);
        double dx = endCenter.x() - startCenter.x();
        double dy = endCenter.y() - startCenter.y();
        double distance = Math.max(1, Math.hypot(dx, dy));
        double ux = dx / distance;
        double uy = dy / distance;
        double startPadding = from.type() == NodeType.THREAD
                ? 67 : resourceRayPadding(ux, uy);
        double endPadding = to.type() == NodeType.THREAD
                ? 67 : resourceRayPadding(ux, uy);
        double startX = startCenter.x() + ux * startPadding;
        double startY = startCenter.y() + uy * startPadding;
        double endX = endCenter.x() - ux * endPadding;
        double endY = endCenter.y() - uy * endPadding;
        String color = graphEdgeColor(from, to, request);
        Line line = new Line(startX, startY, endX, endY);
        line.setStroke(Color.web(color));
        line.setStrokeWidth(graphEdgeWidth(from, to));
        line.setMouseTransparent(true);
        Polygon arrow = new Polygon(
                endX, endY,
                endX - ux * 13 - uy * 6, endY - uy * 13 + ux * 6,
                endX - ux * 13 + uy * 6, endY - uy * 13 - ux * 6);
        arrow.setFill(Color.web(color));
        arrow.setMouseTransparent(true);
        graphCanvas.getChildren().addAll(line, arrow);

        Label edgeName = label(request ? "REQUEST" : "ASSIGNMENT",
                request ? "rag-request-label" : "rag-assignment-label");
        edgeName.setMouseTransparent(true);
        edgeName.setLayoutX((startX + endX) / 2 - 33);
        edgeName.setLayoutY((startY + endY) / 2 - (request ? 18 : -2));
        graphCanvas.getChildren().add(edgeName);
    }

    private double resourceRayPadding(double ux, double uy) {
        double horizontal = Math.abs(ux) < 0.001
                ? Double.POSITIVE_INFINITY : 94 / Math.abs(ux);
        double vertical = Math.abs(uy) < 0.001
                ? Double.POSITIVE_INFINITY : 52 / Math.abs(uy);
        return Math.min(horizontal, vertical);
    }

    private String graphEdgeColor(NodeKey from, NodeKey to, boolean request) {
        if (isConfirmedCycleEdge(from, to)) {
            return "#d94b4b";
        }
        if (isPossibleCycleEdge(from, to)) {
            return "#d88424";
        }
        if (selectedGraphNode != null
                && !selectedGraphNode.equals(from) && !selectedGraphNode.equals(to)) {
            return "#c7cbd4";
        }
        return request ? "#e68a2e" : "#3aa879";
    }

    private double graphEdgeWidth(NodeKey from, NodeKey to) {
        if (isConfirmedCycleEdge(from, to)) {
            return 4;
        }
        return isPossibleCycleEdge(from, to) ? 3.5 : 2.5;
    }

    private boolean isConfirmedCycleEdge(NodeKey from, NodeKey to) {
        return isCycleEdge(from, to, resourceAllocationGraph.confirmedCycle());
    }

    private boolean isPossibleCycleEdge(NodeKey from, NodeKey to) {
        return isCycleEdge(from, to, resourceAllocationGraph.possibleCycle());
    }

    private boolean isCycleEdge(NodeKey from, NodeKey to, List<NodeKey> cycle) {
        if (cycle.isEmpty()) {
            return false;
        }
        for (int index = 0; index < cycle.size(); index++) {
            NodeKey current = cycle.get(index);
            NodeKey next = cycle.get((index + 1) % cycle.size());
            if (current.equals(from) && next.equals(to)) {
                return true;
            }
        }
        return false;
    }

    private void selectGraphNode(NodeKey key) {
        selectedGraphNode = key;
        renderResourceGraph();
    }

    private void showNoGraphSelection() {
        graphDetails.setText("Select a thread or resource node to inspect its observed relationships.");
        inspectGraphThreadButton.setDisable(true);
    }

    private void updateGraphNodeDetails(NodeKey key) {
        if (key.type() == NodeType.THREAD) {
            inspectGraphThreadButton.setDisable(showingGraphDemo);
            ThreadSnapshot thread = graphThreadsById.get(Long.parseLong(key.id()));
            if (thread == null) {
                showNoGraphSelection();
                return;
            }
            List<String> requested = resourceAllocationGraph.requests().stream()
                    .filter(edge -> edge.threadId() == thread.threadId())
                    .map(edge -> edge.resourceId()
                            + (edge.ownerThreadId() >= 0
                                    ? " (owner T" + edge.ownerThreadId() + ")"
                                    : " (owner unavailable)"))
                    .toList();
            boolean confirmed = resourceAllocationGraph.confirmedDeadlockedThreadIds()
                    .contains(thread.threadId());
            graphDetails.setText("THREAD · " + thread.threadName()
                    + System.lineSeparator() + "ID: " + thread.threadId()
                    + System.lineSeparator() + "State: " + thread.state()
                    + System.lineSeparator() + "Requests: "
                    + (requested.isEmpty() ? "none observed" : String.join(", ", requested))
                    + System.lineSeparator() + "Owns: "
                    + (thread.ownedLocks().isEmpty()
                            ? "no owned lock details reported"
                            : String.join(", ", thread.ownedLocks()))
                    + System.lineSeparator() + "Deadlock status: "
                    + (showingGraphDemo
                            ? graphDemoStage == 4 ? "simulated demonstration participant"
                                    : "simulation only; not a live finding"
                            : confirmed ? "confirmed by ThreadMXBean"
                                    : "not confirmed by ThreadMXBean"));
        } else {
            inspectGraphThreadButton.setDisable(true);
            Resource resource = graphResourcesById.get(key.id());
            if (resource == null) {
                showNoGraphSelection();
                return;
            }
            List<String> owners = resourceAllocationGraph.assignments().stream()
                    .filter(edge -> edge.resourceId().equals(resource.id()))
                    .map(edge -> graphThreadsById.get(edge.threadId()))
                    .filter(thread -> thread != null)
                    .map(thread -> thread.threadName() + " (T" + thread.threadId() + ")")
                    .toList();
            List<String> waiters = resourceAllocationGraph.requests().stream()
                    .filter(edge -> edge.resourceId().equals(resource.id()))
                    .map(edge -> graphThreadsById.get(edge.threadId()))
                    .filter(thread -> thread != null)
                    .map(thread -> thread.threadName() + " (T" + thread.threadId() + ")")
                    .toList();
            graphDetails.setText("LOCK RESOURCE · " + resource.displayName()
                    + System.lineSeparator() + "Instance count: "
                    + (resource.instanceCount() == 1 ? "one identified lock instance"
                            : "unavailable from this snapshot")
                    + System.lineSeparator() + "Owner(s): "
                    + (owners.isEmpty() ? "none confirmed" : String.join(", ", owners))
                    + System.lineSeparator() + "Waiting thread(s): "
                    + (waiters.isEmpty() ? "none observed" : String.join(", ", waiters)));
        }
    }

    private void updateGraphExplanation() {
        if (resourceAllocationGraph == null || graphSnapshot == null) {
            graphExplanation.setText("No monitoring snapshot is available.");
            return;
        }
        if (showingGraphDemo) {
            graphExplanation.setText(graphDemoExplanation());
            return;
        }
        ResourceAllocationGraph graph = resourceAllocationGraph;
        if (!graph.confirmedCycle().isEmpty()) {
            graphExplanation.setText(confirmedCycleExplanation(graph));
        } else if (graph.hasConfirmedDeadlock()) {
            graphExplanation.setText("ThreadMXBean confirms "
                    + graph.confirmedDeadlockedThreadIds().size()
                    + " deadlocked thread(s), but the snapshot does not contain enough "
                    + "lock-owner details to draw the complete cycle. Red thread nodes are "
                    + "confirmed; missing edges are not inferred.");
        } else if (!graph.possibleCycle().isEmpty()) {
            graphExplanation.setText("The sampled ownership/request edges form a possible "
                    + "circular wait, but ThreadMXBean did not confirm a deadlock in this "
                    + "snapshot. Treat the cycle as a warning, not a confirmed finding. "
                    + "The red deadlock styling is reserved for detector-confirmed participants.");
        } else if (!graph.requests().isEmpty()) {
            RequestEdge request = graph.requests().get(0);
            ThreadSnapshot waiter = graphThreadsById.get(request.threadId());
            ThreadSnapshot owner = graphThreadsById.get(request.ownerThreadId());
            graphExplanation.setText("A normal lock request is observed: "
                    + (waiter == null ? "Thread T" + request.threadId()
                            : waiter.threadName() + " (T" + waiter.threadId() + ")")
                    + " is waiting for " + request.resourceId()
                    + (owner == null ? "; its owner is unavailable in this sample."
                            : ", which is owned by " + owner.threadName()
                                    + " (T" + owner.threadId() + ").")
                    + " One waiting relationship alone is not a confirmed deadlock.");
        } else if (!graph.resources().isEmpty()) {
            graphExplanation.setText("The snapshot shows locks currently held, but no thread "
                    + "requesting a lock. A lock being owned is not a deadlock.");
        } else {
            graphExplanation.setText("The runtime reported no lock ownership or request details "
                    + "for this snapshot. No deadlock is inferred.");
        }
    }

    private String confirmedCycleExplanation(ResourceAllocationGraph graph) {
        List<String> relationships = new ArrayList<>();
        for (int index = 0; index < graph.confirmedCycle().size(); index++) {
            NodeKey threadKey = graph.confirmedCycle().get(index);
            NodeKey resourceKey =
                    graph.confirmedCycle().get((index + 1) % graph.confirmedCycle().size());
            if (threadKey.type() != NodeType.THREAD
                    || resourceKey.type() != NodeType.RESOURCE) {
                continue;
            }
            ThreadSnapshot waiter = graphThreadsById.get(Long.parseLong(threadKey.id()));
            RequestEdge request = graph.requests().stream()
                    .filter(edge -> edge.threadId() == Long.parseLong(threadKey.id())
                            && edge.resourceId().equals(resourceKey.id()))
                    .findFirst().orElse(null);
            ThreadSnapshot owner = request == null
                    ? null : graphThreadsById.get(request.ownerThreadId());
            relationships.add((waiter == null ? "Thread " + threadKey.id()
                    : waiter.threadName() + " (T" + waiter.threadId() + ")")
                    + " waits for " + resourceKey.id()
                    + (owner == null ? "" : ", held by " + owner.threadName()
                            + " (T" + owner.threadId() + ")"));
        }
        return "CONFIRMED DEADLOCK: " + String.join("; ", relationships)
                + ". Each thread is waiting for a lock held by another thread in this cycle, "
                + "so none can acquire its requested lock. ThreadMXBean confirmed the "
                + "deadlocked participants.";
    }

    private void loadGraphHistory(int index) {
        if (index < 0 || index >= recentSessionRecords.size() || database == null) {
            return;
        }
        AppDatabase.MonitoringSessionRecord session = recentSessionRecords.get(index);
        graphHistorySelected = true;
        selectedGraphHistorySnapshot = null;
        graphHistoricalDescription = "Historical · " + session.applicationName();
        graphCycleFocused = false;
        graphSummary.setText("Loading historical snapshot…");
        AppDatabase activeDatabase = database;
        persistenceExecutor.execute(() -> {
            try {
                var stored = activeDatabase.latestSnapshot(session.id());
                Platform.runLater(() -> {
                    if (shuttingDown) {
                        return;
                    }
                    if (graphHistoryChoice.getSelectionModel().getSelectedIndex() != index) {
                        return;
                    }
                    if (stored.isEmpty()) {
                        resourceAllocationGraph = null;
                        graphSnapshot = null;
                        graphModeLabel.setText("Historical · " + session.applicationName());
                        graphSummary.setText("This session has no saved snapshots.");
                        graphCanvas.getChildren().clear();
                        graphDetails.setText("No historical graph data is available.");
                        graphExplanation.setText(
                                "The session exists, but no thread snapshot was recorded.");
                        return;
                    }
                    selectedGraphHistorySnapshot = stored.get();
                    graphHistoricalDescription = "Historical · " + session.applicationName()
                            + " · " + SESSION_TIME_FORMAT.format(stored.get().capturedAt());
                    showResourceGraph(selectedGraphHistorySnapshot,
                            graphHistoricalDescription, false);
                });
            } catch (Exception error) {
                Platform.runLater(() -> {
                    if (!shuttingDown) {
                        graphSummary.setText(
                                "Unable to load historical graph: " + error.getMessage());
                    }
                });
            }
        });
    }

    private void returnGraphToLive() {
        if (showingGraphDemo) {
            showingGraphDemo = false;
            if (graphDemoTransition != null) {
                graphDemoTransition.stop();
            }
            graphDemoButton.setText("Play simulated 5-step demo");
        }
        graphHistorySelected = false;
        selectedGraphHistorySnapshot = null;
        graphHistoricalDescription = null;
        graphHistoryChoice.getSelectionModel().clearSelection();
        graphCycleFocused = false;
        if (latestSnapshot == null) {
            graphModeLabel.setText("Live · waiting for a snapshot");
            graphSummary.setText("No live monitoring snapshot is available.");
            resourceAllocationGraph = null;
            graphSnapshot = null;
            graphCanvas.getChildren().clear();
            graphDetails.setText("Start monitoring to view live lock relationships.");
            graphExplanation.setText("No live monitoring data is available.");
        } else {
            showResourceGraph(latestSnapshot, "Live · " + monitoredApplicationName, false);
        }
    }

    private void focusConfirmedCycle() {
        if (resourceAllocationGraph == null
                || resourceAllocationGraph.confirmedCycle().isEmpty()) {
            graphExplanation.setText(
                    "No complete ThreadMXBean-confirmed deadlock cycle is available to focus.");
            return;
        }
        graphCycleFocused = true;
        selectedGraphNode = null;
        renderResourceGraph();
    }

    private void resetGraphView() {
        graphCycleFocused = false;
        selectedGraphNode = null;
        setGraphZoom(1);
        graphScroll.setHvalue(0);
        graphScroll.setVvalue(0);
        if (resourceAllocationGraph != null) {
            renderResourceGraph();
            updateGraphExplanation();
        }
    }

    private void setGraphZoom(double zoom) {
        double bounded = Math.max(0.6, Math.min(2.0, zoom));
        graphZoom.setX(bounded);
        graphZoom.setY(bounded);
    }

    private void toggleGraphDemo() {
        if (showingGraphDemo) {
            if (graphDemoTransition != null) {
                graphDemoTransition.stop();
            }
            showingGraphDemo = false;
            graphDemoButton.setText("Play simulated 5-step demo");
            graphCycleFocused = false;
            selectedGraphNode = null;
            if (graphHistorySelected && selectedGraphHistorySnapshot != null) {
                showResourceGraph(selectedGraphHistorySnapshot,
                        graphHistoricalDescription == null
                                ? "Historical · selected saved session"
                                : graphHistoricalDescription,
                        false);
            } else if (latestSnapshot != null) {
                graphHistorySelected = false;
                showResourceGraph(latestSnapshot,
                        "Live · " + monitoredApplicationName, false);
            }
            return;
        }
        showingGraphDemo = true;
        graphHistoryChoice.getSelectionModel().clearSelection();
        selectedGraphNode = null;
        graphCycleFocused = false;
        graphDemoButton.setText("Stop demo · return to monitoring");
        graphDemoStage = 1;
        showResourceGraph(graphDemoSnapshot(graphDemoStage),
                "SIMULATED DEMONSTRATION · not live monitoring · not stored", true);
        scheduleNextGraphDemoStep();
    }

    private void scheduleNextGraphDemoStep() {
        graphDemoTransition = new PauseTransition(Duration.seconds(1.5));
        graphDemoTransition.setOnFinished(event -> {
            if (!showingGraphDemo) {
                return;
            }
            if (graphDemoStage >= 5) {
                graphDemoButton.setText("Return to monitoring");
                return;
            }
            graphDemoStage++;
            showResourceGraph(graphDemoSnapshot(graphDemoStage),
                    "SIMULATED DEMONSTRATION · not live monitoring · not stored", true);
            scheduleNextGraphDemoStep();
        });
        graphDemoTransition.play();
    }

    private MonitoringSnapshot graphDemoSnapshot(int stage) {
        String lockA = "DemoLock-R1@demo-instance-1";
        String lockB = "DemoLock-R2@demo-instance-2";
        ThreadSnapshot first = new ThreadSnapshot(
                900001,
                "P1 · Demo worker",
                stage >= 3 ? "BLOCKED" : "RUNNABLE",
                stage >= 3 ? lockB : null,
                stage >= 3 ? 900002 : -1,
                stage >= 3 ? "P2 · Demo worker" : null,
                List.of("SIMULATED: demo step " + stage),
                List.of(lockA));
        ThreadSnapshot second = new ThreadSnapshot(
                900002,
                "P2 · Demo worker",
                stage >= 4 ? "BLOCKED" : "RUNNABLE",
                stage >= 4 ? lockA : null,
                stage >= 4 ? 900001 : -1,
                stage >= 4 ? "P1 · Demo worker" : null,
                List.of("SIMULATED: demo step " + stage),
                stage >= 2 ? List.of(lockB) : List.of());
        List<ThreadSnapshot> threads = List.of(first, second);
        List<ThreadSnapshot> deadlocked = stage >= 5 ? threads : List.of();
        int blocked = stage >= 4 ? 2 : stage >= 3 ? 1 : 0;
        int runnable = threads.size() - blocked;
        return new MonitoringSnapshot(
                java.time.Instant.now(),
                threads.size(), runnable, blocked, 0, 0,
                deadlocked.size(), 0, threads, deadlocked);
    }

    private String graphDemoExplanation() {
        return switch (graphDemoStage) {
            case 1 -> "SIMULATED STEP 1/5: P1 acquires R1. P2 has not acquired a lock yet. "
                    + "The graph shows one assignment arrow R1 → P1; no deadlock exists.";
            case 2 -> "SIMULATED STEP 2/5: P2 acquires R2. Both threads own one different lock. "
                    + "There is still no waiting request and no deadlock.";
            case 3 -> "SIMULATED STEP 3/5: P1 requests R2 and waits because P2 owns it. "
                    + "This is a real-shaped request/assignment relationship inside the "
                    + "isolated teaching simulation, not live monitoring.";
            case 4 -> "SIMULATED STEP 4/5: P2 requests R1 while P1 owns it. The graph now "
                    + "contains a possible circular wait, but this is still only a teaching "
                    + "simulation and is not a live detector finding.";
            case 5 -> "SIMULATED STEP 5/5: The teaching sequence marks the cycle as deadlocked. "
                    + "The red cycle is simulated, not reported by the active JVM or stored "
                    + "in monitoring history.";
            default -> "The graph demo is simulated and never enters monitoring sessions or "
                    + "database history.";
        };
    }

    private record Point(double x, double y) {
    }

    private void selectThread(long threadId) {
        showPage("Threads");
        if (analysisTable == null) {
            return;
        }
        for (int index = 0; index < analysisTable.getItems().size(); index++) {
            if (analysisTable.getItems().get(index).threadId() == threadId) {
                analysisTable.getSelectionModel().select(index);
                analysisTable.scrollTo(index);
                return;
            }
        }
    }

    private Node createEmptyFeaturePage(String title, String emptyTitle, String copy) {
        VBox page = pageRoot();
        page.getChildren().addAll(sectionHeader(title, "Implementation status"),
                emptyPanel(emptyTitle, copy));
        return page;
    }

    private Node createAiPage() {
        VBox page = pageRoot();
        TextArea conversation = new TextArea();
        conversation.setEditable(false);
        conversation.setWrapText(true);
        conversation.setPrefRowCount(16);
        conversation.setPromptText("Your conversation with LockLens AI will appear here.");
        conversation.getStyleClass().add("read-only-area");

        TextField question = new TextField();
        question.setPromptText("Ask a question about Java concurrency or this monitoring session");
        HBox.setHgrow(question, Priority.ALWAYS);
        Button send = new Button("Send");
        send.getStyleClass().add("primary-button");
        Button stop = new Button("Stop");
        stop.getStyleClass().add("secondary-button");
        stop.setDisable(true);
        Button retry = new Button("Retry");
        retry.getStyleClass().add("secondary-button");
        retry.setDisable(true);
        Button clear = new Button("Clear");
        clear.getStyleClass().add("secondary-button");

        javafx.event.EventHandler<javafx.event.ActionEvent> submit = event -> {
            String userQuestion = question.getText().trim();
            if (userQuestion.isEmpty() || send.isDisabled()) {
                return;
            }
            lastUserQuestion = userQuestion;
            conversation.appendText("You: " + userQuestion + System.lineSeparator());
            question.clear();
            if (!aiService.isConfigured()) {
                conversation.appendText("LockLens AI: Set OPENAI_API_KEY to enable AI assistance."
                        + System.lineSeparator() + System.lineSeparator());
                retry.setDisable(false);
                conversation.positionCaret(conversation.getLength());
                return;
            }
            send.setDisable(true);
            clear.setDisable(true);
            retry.setDisable(true);
            conversation.appendText("LockLens AI: Preparing relevant application context…"
                    + System.lineSeparator() + System.lineSeparator());
            conversation.positionCaret(conversation.getLength());
            String currentEvidence = evidenceText(latestSnapshot);
            List<OpenAiAssistantService.ConversationTurn> history =
                    recentConversationHistory();
            AppDatabase activeDatabase = database;
            long activeSessionId = databaseSessionId;
            try {
                persistenceExecutor.execute(() -> {
                    StringBuilder evidence = new StringBuilder(currentEvidence);
                    if (activeDatabase == null) {
                        evidence.append("\nHistorical session context: unavailable because "
                                + "the local SQLite database is unavailable.\n");
                    } else {
                        try {
                            evidence.append(historicalSessionEvidence(
                                    activeDatabase, activeSessionId));
                        } catch (Exception error) {
                            logger.warn("Unable to load historical context for the AI request.",
                                    error);
                            evidence.append("\nHistorical session context: unavailable because "
                                    + "the local database query failed: ")
                                    .append(error.getMessage()).append('\n');
                            Platform.runLater(() -> addEvent(
                                    "AI historical context unavailable: " + error.getMessage()));
                        }
                    }
                    String requestEvidence = evidence.toString();
                    Platform.runLater(() -> {
                        if (!shuttingDown) {
                            requestAiAnswer(userQuestion, requestEvidence, history,
                                    conversation, send, stop, retry, clear);
                        }
                    });
                });
            } catch (RuntimeException error) {
                send.setDisable(false);
                clear.setDisable(false);
                retry.setDisable(false);
                conversation.appendText("LockLens AI: Unable to prepare application context: "
                        + error.getMessage() + System.lineSeparator() + System.lineSeparator());
                conversation.positionCaret(conversation.getLength());
            }
        };
        send.setOnAction(submit);
        question.setOnAction(submit);
        stop.setOnAction(event -> {
            if (activeAiTask != null) {
                activeAiTask.cancel(true);
            }
            if (activeAiFuture != null) {
                activeAiFuture.cancel(true);
            }
        });
        retry.setOnAction(event -> {
            if (lastUserQuestion != null) {
                question.setText(lastUserQuestion);
                send.fire();
            }
        });
        clear.setOnAction(event -> {
            Alert confirmation = new Alert(
                    Alert.AlertType.CONFIRMATION,
                    "Clear this conversation and its remembered context?",
                    ButtonType.OK,
                    ButtonType.CANCEL);
            confirmation.setTitle("Clear conversation");
            if (confirmation.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
                conversation.clear();
                aiHistory.clear();
                lastUserQuestion = null;
                retry.setDisable(true);
            }
        });
        HBox suggestions = new HBox(8);
        addSuggestion(suggestions, conversation, question, send,
                "How do I use self-monitoring?");
        addSuggestion(suggestions, conversation, question, send,
                "How many threads are running?");
        addSuggestion(suggestions, conversation, question, send,
                "Show my latest monitoring session.");
        VBox conversationPanel = new VBox(10);
        conversationPanel.getStyleClass().add("panel");
        conversationPanel.setPadding(new Insets(18));
        VBox.setVgrow(conversation, Priority.ALWAYS);
        HBox composer = new HBox(10, question, send, stop, retry, clear);
        composer.setAlignment(Pos.CENTER_LEFT);
        conversationPanel.getChildren().addAll(
                label("Conversation", "panel-title"),
                suggestions,
                conversation,
                composer);
        page.getChildren().addAll(
                sectionHeader("AI Assistant",
                        "Ask naturally about LockLens AI, Java concurrency, or available monitoring data."),
                aiInfoPanel(),
                conversationPanel);
        return page;
    }

    private void requestAiAnswer(
            String userQuestion,
            String evidence,
            List<OpenAiAssistantService.ConversationTurn> history,
            TextArea conversation,
            Button send,
            Button stop,
            Button retry,
            Button clear) {
        String approvalContent = "This request will send the current question, the recent "
                + "conversation below, and the application context below to OpenAI. Review "
                + "the complete content before approving.\n\n"
                + "Current question:\n" + userQuestion
                + "\n\nRecent conversation sent:\n" + conversationHistoryText(history)
                + "\nApplication context sent:\n" + evidence;
        Alert approval = new Alert(
                Alert.AlertType.CONFIRMATION,
                "",
                ButtonType.OK,
                ButtonType.CANCEL);
        approval.setTitle("Approve external AI request");
        approval.setHeaderText("Privacy approval");
        TextArea approvalText = new TextArea(approvalContent);
        approvalText.setEditable(false);
        approvalText.setWrapText(true);
        approvalText.setPrefColumnCount(72);
        approvalText.setPrefRowCount(20);
        approval.getDialogPane().setContent(approvalText);
        approval.setResizable(true);
        if (approval.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            send.setDisable(false);
            clear.setDisable(false);
            conversation.appendText("LockLens AI: Request cancelled; nothing was sent."
                    + System.lineSeparator() + System.lineSeparator());
            conversation.positionCaret(conversation.getLength());
            return;
        }
        stop.setDisable(false);
        conversation.appendText("LockLens AI: Thinking…"
                + System.lineSeparator() + System.lineSeparator());
        conversation.positionCaret(conversation.getLength());
        Task<String> request = new Task<>() {
            @Override
            protected String call() throws Exception {
                return aiService.explain(userQuestion, evidence, history);
            }
        };
        activeAiTask = request;
        request.setOnSucceeded(success -> {
            send.setDisable(false);
            stop.setDisable(true);
            clear.setDisable(false);
            conversation.appendText("LockLens AI: " + request.getValue()
                    + System.lineSeparator() + System.lineSeparator());
            conversation.positionCaret(conversation.getLength());
            aiHistory.add(new OpenAiAssistantService.ConversationTurn("user", userQuestion));
            aiHistory.add(new OpenAiAssistantService.ConversationTurn(
                    "assistant", request.getValue()));
            while (aiHistory.size() > 20) {
                aiHistory.remove(0);
            }
            activeAiTask = null;
            activeAiFuture = null;
        });
        request.setOnFailed(failure -> {
            send.setDisable(false);
            stop.setDisable(true);
            clear.setDisable(false);
            Throwable error = request.getException();
            conversation.appendText("LockLens AI: "
                    + (error == null ? "The AI request failed." : error.getMessage())
                    + System.lineSeparator() + System.lineSeparator());
            conversation.positionCaret(conversation.getLength());
            retry.setDisable(lastUserQuestion == null);
            activeAiTask = null;
            activeAiFuture = null;
        });
        request.setOnCancelled(cancelled -> {
            send.setDisable(false);
            stop.setDisable(true);
            clear.setDisable(false);
            conversation.appendText("LockLens AI: Generation stopped."
                    + System.lineSeparator() + System.lineSeparator());
            conversation.positionCaret(conversation.getLength());
            retry.setDisable(lastUserQuestion == null);
            activeAiTask = null;
            activeAiFuture = null;
        });
        activeAiFuture = aiExecutor.submit(request);
    }

    private List<OpenAiAssistantService.ConversationTurn> recentConversationHistory() {
        int firstIndex = Math.max(0, aiHistory.size() - 10);
        return List.copyOf(aiHistory.subList(firstIndex, aiHistory.size()));
    }

    private String conversationHistoryText(
            List<OpenAiAssistantService.ConversationTurn> history) {
        if (history.isEmpty()) {
            return "None.";
        }
        StringBuilder text = new StringBuilder();
        for (OpenAiAssistantService.ConversationTurn turn : history) {
            text.append("assistant".equalsIgnoreCase(turn.role()) ? "Assistant: " : "You: ")
                    .append(turn.content()).append('\n');
        }
        return text.toString();
    }

    private String historicalSessionEvidence(AppDatabase activeDatabase, long activeSessionId)
            throws Exception {
        List<AppDatabase.MonitoringSessionRecord> sessions =
                activeDatabase.recentSessions(9).stream()
                        .filter(session -> session.id() != activeSessionId)
                        .filter(session -> session.endedAt() != null)
                        .limit(8)
                        .toList();
        if (sessions.isEmpty()) {
            return "\nHistorical monitoring sessions: no completed previous sessions are "
                    + "available in the local database.\n";
        }

        StringBuilder evidence = new StringBuilder("\nHistorical monitoring sessions "
                + "(up to eight recent completed sessions, separate from the current snapshot; "
                + "ordered newest first):\n");
        for (AppDatabase.MonitoringSessionRecord session : sessions) {
            evidence.append("\nHistorical session #").append(session.id())
                    .append(" · ").append(session.applicationName())
                    .append(" · started ").append(session.startedAt())
                    .append(" · ended ").append(session.endedAt())
                    .append(" · stored snapshots ").append(session.snapshotCount()).append('\n');
            var snapshot = activeDatabase.latestSnapshot(session.id());
            if (snapshot.isEmpty()) {
                evidence.append("No snapshot is stored for this session.\n");
            } else {
                evidence.append(aiContextFormatter.snapshotEvidence(snapshot.get(), 15));
            }
        }
        return evidence.toString();
    }

    private void addSuggestion(HBox suggestions, TextArea conversation, TextField question,
                               Button send, String text) {
        Button suggestion = new Button(text);
        suggestion.getStyleClass().add("secondary-button");
        suggestion.setOnAction(event -> {
            question.setText(text);
            send.fire();
        });
        suggestions.getChildren().add(suggestion);
    }

    private String evidenceText(MonitoringSnapshot snapshot) {
        StringBuilder evidence = new StringBuilder();
        evidence.append("CURRENT MONITORING CONTEXT\n")
                .append("Monitoring mode: ")
                .append(currentTargetMonitor == null ? "LockLens self-monitoring"
                        : "user-launched external Java application via local JMX")
                .append('\n');
        evidence.append("Target application: ").append(monitoredApplicationName).append('\n');
        evidence.append("Process ID: ").append(monitoredProcessId).append('\n');
        evidence.append("Dashboard page currently shown: ")
                .append(pageTitle.getText()).append('\n');
        evidence.append("Dashboard monitoring status: ")
                .append(monitoringStatus.getText()).append('\n');
        evidence.append("Sampling status: ")
                .append(monitoringService != null && monitoringService.isRunning()
                        ? "running" : "paused or stopped")
                .append('\n');
        evidence.append("Current database session ID: ")
                .append(databaseSessionId >= 0 ? databaseSessionId : "unavailable").append('\n');
        if (snapshot == null) {
            evidence.append("Current snapshot: unavailable; no monitoring sample has been "
                    + "captured for the current monitoring target.\n");
        } else {
            evidence.append("Current snapshot (not historical):\n");
            evidence.append(aiContextFormatter.snapshotEvidence(snapshot, 50));
            evidence.append("Dashboard aggregate WAITING display: ")
                    .append(snapshot.waitingThreads() + snapshot.timedWaitingThreads())
                    .append(" (WAITING + TIMED_WAITING; not BLOCKED).\n");
        }
        if (analysisTable != null
                && analysisTable.getSelectionModel().getSelectedItem() != null) {
            ThreadSnapshot selectedThread =
                    analysisTable.getSelectionModel().getSelectedItem();
            evidence.append("\nSELECTED THREAD IN THE DASHBOARD\n")
                    .append(selectedThread.threadName()).append(" (#")
                    .append(selectedThread.threadId()).append("), state ")
                    .append(selectedThread.state()).append(", lock ")
                    .append(displayValue(selectedThread.lockName()));
            if (selectedThread.lockOwnerId() >= 0) {
                evidence.append(", owner ").append(selectedThread.lockOwnerName())
                        .append(" (#").append(selectedThread.lockOwnerId()).append(')');
            }
            evidence.append('\n');
        }
        int selectedHistoryIndex = sessionHistory.getSelectionModel().getSelectedIndex();
        if (selectedHistoricalSnapshot != null && selectedHistoryIndex >= 0
                && selectedHistoryIndex < recentSessionRecords.size()) {
            AppDatabase.MonitoringSessionRecord selectedSession =
                    recentSessionRecords.get(selectedHistoryIndex);
            evidence.append("\nSELECTED DATABASE SESSION SNAPSHOT\n")
                    .append(selectedSession.endedAt() == null
                            ? "Active session #" : "Historical session #")
                    .append(selectedSession.id())
                    .append(" · ").append(selectedSession.applicationName())
                    .append(" · started ").append(selectedSession.startedAt()).append('\n');
            evidence.append(aiContextFormatter.snapshotEvidence(selectedHistoricalSnapshot, 50));
        }

        evidence.append("\nLOCAL CAPABILITIES AND DATA AVAILABILITY\n")
                .append("Monitoring database: ")
                .append(database == null ? "unavailable" : "available").append('\n')
                .append("Separate historical alert store: not implemented\n")
                .append("Activity events below are a short in-memory UI list, not persisted "
                        + "alert history.\n");
        if (events.isEmpty()) {
            evidence.append("Recent UI activity: none recorded.\n");
        } else {
            evidence.append("Recent UI activity (newest first):\n");
            events.forEach(activity -> evidence.append("- ").append(activity).append('\n'));
        }
        return evidence.toString();
    }

    private Node createReportsPage() {
        VBox page = pageRoot();
        HBox actions = new HBox(10);
        Button pdf = new Button("Export PDF");
        pdf.getStyleClass().add("secondary-button");
        pdf.setOnAction(event -> exportPdfReport());
        Button json = new Button("Export JSON");
        json.getStyleClass().add("secondary-button");
        json.setOnAction(event -> exportJsonReport());
        Button refreshHistory = new Button("Refresh session history");
        refreshHistory.getStyleClass().add("secondary-button");
        refreshHistory.setOnAction(event -> refreshSessionHistory());
        actions.getChildren().addAll(pdf, json, refreshHistory);
        sessionHistory.setPlaceholder(label(
                "No persisted monitoring sessions are available yet.", "empty-copy"));
        sessionHistory.setPrefHeight(220);
        historyDetails.setWrapText(true);
        historyDetails.getStyleClass().add("panel-subtitle");
        sessionHistory.getSelectionModel().selectedItemProperty().addListener(
                (observable, previous, selected) -> loadSelectedSession());
        VBox historyPanel = new VBox(8);
        historyPanel.getStyleClass().add("panel");
        historyPanel.setPadding(new Insets(18));
        historyPanel.getChildren().addAll(
                label("Recent monitoring sessions", "panel-title"),
                label("Stored snapshots are historical and are not shown as live measurements.",
                        "panel-subtitle"),
                sessionHistory,
                historyDetails);
        page.getChildren().addAll(
                sectionHeader("Reports", "Session reports and exports"),
                actions,
                emptyPanel("Export the latest captured session",
                        "Exports are created only from the most recent actual JVM snapshot."),
                historyPanel);
        return page;
    }

    private void exportPdfReport() {
        MonitoringSnapshot reportSnapshot = snapshotForReport();
        if (reportSnapshot == null) {
            showInfo("No monitoring report",
                    "No stored JVM snapshot is available",
                    "Start monitoring or select a historical session that contains a snapshot.");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save LockLens PDF report");
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("PDF (*.pdf)", "*.pdf"));
        chooser.setInitialFileName("locklens-monitoring-report.pdf");
        File file = chooser.showSaveDialog(window);
        if (file == null) {
            return;
        }
        try {
            new PdfReportExporter().export(file.toPath(), reportSnapshot);
            addEvent("PDF report saved: " + file.getAbsolutePath());
            showInfo("PDF report saved",
                    "Report export completed",
                    file.getAbsolutePath());
        } catch (Exception error) {
            showInfo("PDF export failed",
                    "The report could not be saved",
                    error.getMessage());
        }
    }

    private void exportJsonReport() {
        MonitoringSnapshot reportSnapshot = snapshotForReport();
        if (reportSnapshot == null) {
            showInfo("No monitoring report",
                    "No stored JVM snapshot is available",
                    "Start monitoring or select a historical session that contains a snapshot.");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save LockLens JSON report");
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("JSON (*.json)", "*.json"));
        chooser.setInitialFileName("locklens-monitoring-report.json");
        File file = chooser.showSaveDialog(window);
        if (file == null) {
            return;
        }
        try {
            new ObjectMapper().registerModule(new JavaTimeModule())
                    .writerWithDefaultPrettyPrinter()
                    .writeValue(file, reportSnapshot);
            addEvent("JSON report saved: " + file.getAbsolutePath());
            showInfo("JSON report saved",
                    "Report export completed",
                    file.getAbsolutePath());
        } catch (Exception error) {
            showInfo("JSON export failed",
                    "The report could not be saved",
                    error.getMessage());
        }
    }

    private Node createSettingsPage() {
        VBox page = pageRoot();
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(12);
        VBox monitor = settingsCard("Monitoring",
                "Refresh interval: 2 seconds",
                "Mode and process ID are shown in the monitoring scope",
                "Standalone JARs are launched and verified through local JMX");
        VBox ai = settingsCard("AI API",
                "Provider: OpenAI",
                "API key: " + (aiService.isConfigured() ? "configured" : "OPENAI_API_KEY missing"),
                "Questions and monitoring evidence require per-request approval");
        VBox privacy = settingsCard("Privacy",
                "Source code and private files are not included",
                "Only approved chat and local monitoring context are sent",
                "AI failure does not stop monitoring");
        databaseSettingsStatus = new Label();
        databaseSettingsStatus.getStyleClass().add("settings-line");
        VBox databaseCard = settingsCard("Database", databaseSettingsStatus,
                "Location: " + System.getProperty("user.home") + "\\.locklensai\\locklens.db",
                "Real snapshots are stored by monitoring session");
        updateDatabaseSettingsStatus();

        configureResponsiveGrid(grid, List.of(monitor, ai, privacy, databaseCard), 2, 1, 900);
        page.getChildren().addAll(
                sectionHeader("Settings", "Application preferences and implementation status"),
                grid);
        return page;
    }

    private VBox settingsCard(String title, String... lines) {
        VBox card = new VBox(9);
        card.getStyleClass().add("panel");
        card.setPadding(new Insets(18));
        card.getChildren().add(label(title, "panel-title"));
        for (String line : lines) {
            card.getChildren().add(label(line, "settings-line"));
        }
        return card;
    }

    private VBox settingsCard(String title, Label dynamicLine, String... lines) {
        VBox card = new VBox(9);
        card.getStyleClass().add("panel");
        card.setPadding(new Insets(18));
        card.getChildren().addAll(label(title, "panel-title"), dynamicLine);
        for (String line : lines) {
            card.getChildren().add(label(line, "settings-line"));
        }
        return card;
    }

    private void updateDatabaseSettingsStatus() {
        if (databaseSettingsStatus != null) {
            databaseSettingsStatus.setText(
                    "SQLite: " + (database == null ? "unavailable" : "enabled"));
        }
    }

    private Node aiInfoPanel() {
        VBox panel = new VBox(8);
        panel.getStyleClass().add("privacy-panel");
        panel.setPadding(new Insets(16));
        panel.getChildren().addAll(
                label("Privacy approval required", "panel-title"),
                label("The question, recent chat, and exact application context are shown "
                                + "before each external request.",
                        "panel-subtitle"));
        return panel;
    }

    private VBox textAreaPanel(String title, String text) {
        VBox panel = new VBox(8);
        panel.getStyleClass().add("panel");
        panel.setPadding(new Insets(18));
        TextArea area = new TextArea(text);
        area.setEditable(false);
        area.setWrapText(true);
        area.setPrefRowCount(12);
        area.getStyleClass().add("read-only-area");
        VBox.setVgrow(area, Priority.ALWAYS);
        panel.getChildren().addAll(label(title, "panel-title"), area);
        VBox.setVgrow(panel, Priority.ALWAYS);
        return panel;
    }

    private VBox pageRoot() {
        VBox page = new VBox(16);
        page.getStyleClass().add("page");
        page.setPadding(new Insets(22, 30, 28, 30));
        page.setMinWidth(0);
        return page;
    }

    private HBox sectionHeader(String title, String subtitle) {
        VBox text = new VBox(3,
                label(title, "section-title"),
                label(subtitle, "section-subtitle"));
        HBox header = new HBox(text);
        header.setAlignment(Pos.CENTER_LEFT);
        return header;
    }

    private VBox emptyPanel(String title, String copy) {
        VBox panel = new VBox(8);
        panel.getStyleClass().add("empty-panel");
        panel.setAlignment(Pos.CENTER);
        panel.setPadding(new Insets(44));
        VBox.setVgrow(panel, Priority.ALWAYS);
        Label titleLabel = label(title, "empty-title");
        Label copyLabel = label(copy, "empty-copy");
        copyLabel.setWrapText(true);
        copyLabel.setMaxWidth(620);
        copyLabel.setAlignment(Pos.CENTER);
        panel.getChildren().addAll(titleLabel, copyLabel);
        return panel;
    }

    private Node metricCard(String title, Label value, String detail, String accent) {
        VBox card = new VBox(8);
        card.getStyleClass().addAll("metric-card", "accent-" + accent);
        card.setPadding(new Insets(16));
        value.getStyleClass().add("metric-value");
        card.getChildren().addAll(
                label(title, "metric-title"),
                value,
                label(detail, "metric-detail"));
        return card;
    }

    private Node compactStat(String title, Label value) {
        VBox card = new VBox(4);
        card.getStyleClass().add("compact-stat");
        card.setPadding(new Insets(11, 14, 11, 14));
        value.getStyleClass().setAll("compact-value");
        card.getChildren().addAll(label(title, "metric-title"), value);
        HBox.setHgrow(card, Priority.ALWAYS);
        return card;
    }

    private Label label(String text, String style) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        label.setWrapText(true);
        label.setMaxWidth(Double.MAX_VALUE);
        return label;
    }

    private void showSnapshot(MonitoringSnapshot snapshot) {
        latestSnapshot = snapshot;
        saveSnapshot(snapshot);
        if (monitoringService == null || !monitoringService.isRunning()) {
            updatedAt.setText("Last update " + TIME_FORMAT.format(snapshot.capturedAt()));
            clearLiveMeasurements();
            return;
        }

        threadRows.setAll(snapshot.threads());
        scopeNote.setText((currentTargetMonitor == null
                ? "Self-monitoring" : "External JVM")
                + " · PID " + monitoredProcessId);
        totalValue.setText(Integer.toString(snapshot.totalThreads()));
        runningValue.setText(Integer.toString(snapshot.runnableThreads()));
        blockedValue.setText(Integer.toString(snapshot.blockedThreads()));
        waitingValue.setText(Integer.toString(
                snapshot.waitingThreads() + snapshot.timedWaitingThreads()));
        liveTotalValue.setText(Integer.toString(snapshot.totalThreads()));
        liveBlockedValue.setText(Integer.toString(snapshot.blockedThreads()));
        liveWaitingValue.setText(Integer.toString(
                snapshot.waitingThreads() + snapshot.timedWaitingThreads()));
        deadlockedValue.setText(Integer.toString(snapshot.deadlockedThreads()));
        updatedAt.setText("Updated " + TIME_FORMAT.format(snapshot.capturedAt()));
        activityUpdated.setText(updatedAt.getText());
        monitoringStatus.setText("Live · " + monitoredApplicationName);
        monitoringStatusValue.setText("LIVE");
        activeApplicationsValue.setText("1");
        targetProcessValue.setText(Long.toString(monitoredProcessId));
        monitoringStatus.getStyleClass().setAll(
                "top-status-text", "status-ok");
        updateMonitorAction();

        threadSeries.getData().setAll(
                new XYChart.Data<>("Runnable", snapshot.runnableThreads()),
                new XYChart.Data<>("Blocked", snapshot.blockedThreads()),
                new XYChart.Data<>("Waiting", snapshot.waitingThreads()),
                new XYChart.Data<>("Timed waiting", snapshot.timedWaitingThreads()));

        updateDeadlockEvidence(snapshot);
        updateLockGraph(snapshot);
        addSnapshotEvents(snapshot);
    }

    private void clearLiveMeasurements() {
        totalValue.setText("—");
        runningValue.setText("—");
        blockedValue.setText("—");
        waitingValue.setText("—");
        deadlockedValue.setText("—");
        liveTotalValue.setText("—");
        liveBlockedValue.setText("—");
        liveWaitingValue.setText("—");
        activeApplicationsValue.setText("—");
        targetProcessValue.setText("—");
        threadRows.clear();
        threadSeries.getData().clear();
        deadlockSummary.setText("No active monitoring session");
        deadlockEvidence.getChildren().setAll(
                label("Live deadlock data is unavailable while monitoring is stopped.",
                        "empty-copy"));
        graphSummary.setText("No active monitoring session");
        if (!showingGraphDemo && !graphHistorySelected) {
            resourceAllocationGraph = null;
            graphSnapshot = null;
            graphCanvas.getChildren().clear();
            graphModeLabel.setText("No active monitoring");
            graphDetails.setText("Live lock relationships are unavailable while monitoring is stopped.");
            graphExplanation.setText("Start monitoring to view live lock relationships.");
        }
    }

    private void handleMonitoringError(ThreadMonitor source, RuntimeException error) {
        if (shuttingDown || monitoringService == null
                || !monitoringService.isCurrentMonitor(source)) {
            return;
        }
        if (source instanceof JmxJvmMonitor target) {
            handleTargetExit(target, "Target disconnected: " + error.getMessage());
            return;
        }
        monitoringStatus.setText("Monitoring error");
        monitoringStatusValue.setText("ERROR");
        monitoringStatus.getStyleClass().setAll("top-status-text", "status-error");
        scopeNote.setText("Monitoring error · " + error.getMessage());
        clearLiveMeasurements();
        addEvent("Self-monitoring error: " + error.getMessage());
        updateMonitorAction();
    }

    private void handleTargetExit(JmxJvmMonitor target, String reason) {
        if (shuttingDown || !launchedTarget || currentTargetMonitor != target) {
            return;
        }
        returnToSelfMonitoring(reason + " · " + target.applicationName());
    }

    private void returnToSelfMonitoring(String reason) {
        launchedTarget = false;
        String oldTargetName = currentTargetMonitor == null
                ? null : currentTargetMonitor.applicationName();
        currentTargetMonitor = null;
        latestSnapshot = null;
        selectedHistoricalSnapshot = null;
        monitoringService.setMonitor(new JvmThreadMonitor());
        monitoredApplicationName = "LockLens AI";
        monitoredProcessId = ProcessHandle.current().pid();
        boolean disconnected = reason.startsWith("Target disconnected")
                || reason.startsWith("Target process exited");
        scopeName.setText(monitoredApplicationName);
        scopeNote.setText("Self-monitoring · PID " + monitoredProcessId
                + (oldTargetName == null ? "" : " · " + oldTargetName
                        + (disconnected ? " disconnected" : " stopped")));
        if (oldTargetName != null) {
            jarSelectionInfo.setText("Target "
                    + (disconnected ? "disconnected: " : "stopped: ") + oldTargetName);
        }
        monitoringStatus.setText("Starting self-monitoring");
        monitoringStatusValue.setText("STARTING");
        monitoringStatus.getStyleClass().setAll("top-status-text", "status-paused");
        clearLiveMeasurements();
        startDatabaseSession(monitoredApplicationName);
        addEvent(reason);
        monitoringService.start();
        updateMonitorAction();
    }

    private void updateDeadlockEvidence(MonitoringSnapshot snapshot) {
        int count = snapshot.deadlockedThreads();
        deadlockSummary.setText(count == 0
                ? "No confirmed deadlocks in the latest sample · "
                        + TIME_FORMAT.format(snapshot.capturedAt())
                : count + " deadlocked thread(s) confirmed · "
                        + TIME_FORMAT.format(snapshot.capturedAt()));
        if (count == 0) {
            deadlockEvidence.getChildren().setAll(
                    label("No confirmed deadlocks detected.", "empty-copy"));
            return;
        }

        deadlockEvidence.getChildren().clear();
        for (ThreadSnapshot thread : snapshot.deadlockedThreadDetails()) {
            VBox item = new VBox(6);
            item.getStyleClass().add("deadlock-item");
            item.setPadding(new Insets(12));
            item.getChildren().addAll(
                    label(thread.threadName() + "  ·  #" + thread.threadId()
                            + "  ·  " + thread.state(), "panel-title"),
                    label("Waiting on: " + displayValue(thread.lockName()), "settings-line"),
                    label(thread.lockOwnerId() < 0
                            ? "Lock owner: unavailable"
                            : "Lock owner: " + thread.lockOwnerName()
                                    + "  ·  #" + thread.lockOwnerId(), "settings-line"));
            if (!thread.stackTrace().isEmpty()) {
                item.getChildren().add(label(
                        "At " + thread.stackTrace().get(0), "code-line"));
            }
            deadlockEvidence.getChildren().add(item);
        }
    }

    private void addSnapshotEvents(MonitoringSnapshot snapshot) {
        if (events.isEmpty()) {
            addEvent("Live JVM monitoring started");
        }
        if (!wasDeadlocked && snapshot.deadlockedThreads() > 0) {
            addEvent("Confirmed deadlock detected: " + snapshot.deadlockedThreads() + " thread(s)");
        } else if (wasDeadlocked && snapshot.deadlockedThreads() == 0) {
            addEvent("No confirmed deadlock in the latest snapshot");
        }
        wasDeadlocked = snapshot.deadlockedThreads() > 0;
    }

    private void toggleMonitoring() {
        if (monitoringService == null) {
            return;
        }
        if (launchedTarget) {
            returnToSelfMonitoring("Target stopped by user");
            return;
        }
        if (monitoringService.isRunning()) {
            monitoringService.pause();
            monitoringStatus.setText("Stopped");
            monitoringStatus.getStyleClass().setAll("top-status-text", "status-paused");
            monitoringStatusValue.setText("STOPPED");
            clearLiveMeasurements();
            addEvent("Monitoring paused by user");
        } else {
            monitoringService.start();
            monitoringStatus.setText("Starting · " + monitoredApplicationName);
            monitoringStatus.getStyleClass().setAll("top-status-text", "status-ok");
            monitoringStatusValue.setText("STARTING");
            activeApplicationsValue.setText("—");
            addEvent("Monitoring resumed by user");
        }
        updateMonitorAction();
    }

    private void updateMonitorAction() {
        if (launchedTarget) {
            monitorAction.setText("Stop target");
            liveMonitorAction.setText("Stop target");
            return;
        }
        boolean running = monitoringService != null && monitoringService.isRunning();
        String text = running ? "Pause monitoring"
                : latestSnapshot == null ? "Start monitoring" : "Resume monitoring";
        monitorAction.setText(text);
        liveMonitorAction.setText(text);
    }

    private void showPage(String name) {
        ToggleButton navItem = navItems.get(name);
        if (navItem != null) {
            navItem.setSelected(true);
        }
        pageTitle.setText(name);
        pageSubtitle.setText(subtitleFor(name));
        showOnly(name);
    }

    private void showOnly(String name) {
        Node target = pages.get(name);
        for (Node node : contentPages.getChildren()) {
            node.setVisible(node == target);
            node.setManaged(node == target);
        }
    }

    private String subtitleFor(String name) {
        return switch (name) {
            case "Overview" -> "Concurrency health and activity";
            case "Monitoring" -> "Current-JVM thread snapshot";
            case "Threads" -> "Individual thread diagnostics";
            case "Lock Analysis" -> "Thread and lock relationships";
            case "Deadlock Analysis" -> "Confirmed findings and risk analysis";
            case "AI Assistant" -> "Explain evidence and review recommendations";
            case "Reports" -> "Generate and export analysis reports";
            case "Settings" -> "Monitoring, privacy, and application setup";
            default -> "";
        };
    }

    private void toggleSidebar(Button collapse) {
        collapsed = !collapsed;
        sidebar.setPrefWidth(collapsed ? 72 : 224);
        sidebarScroll.setPrefWidth(collapsed ? 72 : 224);
        for (Node node : sidebar.getChildren()) {
            if (node instanceof HBox brand) {
                brand.getChildren().stream()
                        .filter(VBox.class::isInstance)
                        .forEach(child -> {
                            child.setVisible(!collapsed);
                            child.setManaged(!collapsed);
                        });
            }
            if (node instanceof VBox box) {
                if (box.getStyleClass().contains("sidebar-scope")) {
                    box.setVisible(!collapsed);
                    box.setManaged(!collapsed);
                }
                for (Node child : box.getChildren()) {
                    if (child instanceof HBox brand && !brand.getStyleClass().contains("sidebar-scope")) {
                        for (Node brandNode : brand.getChildren()) {
                            if (brandNode instanceof VBox) {
                                brandNode.setVisible(!collapsed);
                                brandNode.setManaged(!collapsed);
                            }
                        }
                    }
                    if (child instanceof ToggleButton button
                            && button.getGraphic() instanceof HBox graphic) {
                        graphic.getChildren().stream()
                                .filter(Label.class::isInstance)
                                .map(Label.class::cast)
                                .skip(1)
                                .forEach(label -> {
                                    label.setVisible(!collapsed);
                                    label.setManaged(!collapsed);
                                });
                    }
                    if (child instanceof ToggleButton button
                            && button.getGraphic() instanceof Label label) {
                        label.setVisible(!collapsed);
                        label.setManaged(!collapsed);
                    }
                }
            }
        }
        collapse.setText(collapsed ? "Expand" : "Collapse");
    }

    private void showInfo(String title, String header, String content) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(header);
        alert.setContentText(content);
        alert.showAndWait();
    }

    private void addEvent(String message) {
        events.add(0, TIME_FORMAT.format(java.time.Instant.now()) + "  " + message);
        if (events.size() > 12) {
            events.remove(events.size() - 1);
        }
    }

    private String displayValue(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }
}
