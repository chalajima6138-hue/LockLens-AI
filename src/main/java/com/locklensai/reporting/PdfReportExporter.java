package com.locklensai.reporting;

import com.locklensai.model.MonitoringSnapshot;
import com.locklensai.model.ThreadSnapshot;
import java.io.IOException;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

public final class PdfReportExporter {
    private static final DateTimeFormatter FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                    .withZone(ZoneId.systemDefault());

    public void export(Path output, MonitoringSnapshot snapshot) throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                float y = 760;
                y = text(content, 50, y, "LockLens AI - Monitoring Report");
                y -= 18;
                y = text(content, 50, y,
                        "Captured: " + FORMATTER.format(snapshot.capturedAt()));
                y = text(content, 50, y, "Total threads: " + snapshot.totalThreads());
                y = text(content, 50, y, "Runnable: " + snapshot.runnableThreads());
                y = text(content, 50, y, "Blocked: " + snapshot.blockedThreads());
                y = text(content, 50, y, "Waiting: "
                        + (snapshot.waitingThreads() + snapshot.timedWaitingThreads()));
                y = text(content, 50, y,
                        "Confirmed deadlocked threads: " + snapshot.deadlockedThreads());
                y -= 18;
                y = text(content, 50, y, "Deadlock evidence:");
                if (snapshot.deadlockedThreadDetails().isEmpty()) {
                    y = text(content, 50, y, "No confirmed deadlocks in this snapshot.");
                } else {
                    for (ThreadSnapshot thread : snapshot.deadlockedThreadDetails()) {
                        y = text(content, 50, y,
                                thread.threadName() + " (#" + thread.threadId()
                                        + ") - " + thread.state());
                        y = text(content, 50, y,
                                "Waiting on: " + (thread.lockName() == null
                                        ? "unavailable" : thread.lockName()));
                        if (y < 60) {
                            break;
                        }
                    }
                }
            }
            document.save(output.toFile());
        }
    }

    private float text(PDPageContentStream content, float x, float y, String value)
            throws IOException {
        content.beginText();
        content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11);
        content.setLeading(14);
        content.newLineAtOffset(x, y);
        content.showText(value.replace('\n', ' ').replace('\r', ' '));
        content.endText();
        return y - 16;
    }
}
