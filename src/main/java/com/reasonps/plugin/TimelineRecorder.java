package com.reasonps.plugin;

import java.awt.Canvas;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jcodec.api.SequenceEncoder;
import org.jcodec.scale.AWTUtil;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;
import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.coords.WorldPoint;

/**
 * Records tick-synchronised game telemetry and optional client-window video frames.
 * The video is stored as timestamped JPEG frames so no external codec is required.
 */
public class TimelineRecorder
{
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private final Client client;
    private final Object writerLock = new Object();
    private final AtomicLong frameNumber = new AtomicLong();
    private ExecutorService writerExecutor;
    private ScheduledExecutorService videoExecutor;
    private BufferedWriter writer;
    private BufferedWriter frameIndexWriter;
    private volatile boolean recording;
    private volatile boolean videoRecording;
    private volatile long tick;
    private volatile long startedNanos;
    private Path sessionFolder;
    private volatile int videoFps = 5;
    private volatile List<String> overlayLines = Collections.emptyList();
    private volatile boolean overlayTick = true, overlayPlayer = true, overlayNpcIds = true;
    private volatile boolean overlayProjectileIds = true, overlayGraphicIds = true;
    private volatile boolean overlayCoordinates = true, overlayAnimations = true;
    private volatile int lastProjectileId = -1, lastGraphicId = -1;

    public TimelineRecorder(Client client)
    {
        this.client = client;
    }

    public synchronized void start()
    {
        start(true, 5);
    }

    public synchronized void start(boolean captureVideo, int framesPerSecond)
    {
        if (recording) return;
        try
        {
            Path folder = Paths.get(System.getProperty("user.home"), ".reason", "panda-scripts", "recordings");
            Files.createDirectories(folder);
            String sessionName = "encounter-" + LocalDateTime.now().format(FILE_TIME);
            sessionFolder = folder.resolve(sessionName);
            Files.createDirectories(sessionFolder);
            Files.createDirectories(sessionFolder.resolve("frames"));
            writer = Files.newBufferedWriter(sessionFolder.resolve("timeline.jsonl"), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            frameIndexWriter = Files.newBufferedWriter(sessionFolder.resolve("video-index.jsonl"), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            writerExecutor = Executors.newSingleThreadExecutor(r ->
            {
                Thread thread = new Thread(r, "ReasonPS-Timeline-Writer");
                thread.setDaemon(true);
                return thread;
            });
            tick = 0;
            frameNumber.set(0);
            startedNanos = System.nanoTime();
            recording = true;
            enqueue("{\"type\":\"session\",\"format\":2,\"started\":\"" + LocalDateTime.now()
                + "\",\"videoFramesPerSecond\":" + Math.max(1, Math.min(10, framesPerSecond)) + "}");
            if (captureVideo) startVideoCapture(framesPerSecond);
        }
        catch (IOException ex)
        {
            recording = false;
            closeWriter();
        }
    }

    private void startVideoCapture(int framesPerSecond)
    {
        try
        {
            final int fps = Math.max(1, Math.min(10, framesPerSecond));
            videoFps = fps;
            videoExecutor = Executors.newSingleThreadScheduledExecutor(r ->
            {
                Thread thread = new Thread(r, "ReasonPS-Video-Capture");
                thread.setDaemon(true);
                return thread;
            });
            videoRecording = true;
            videoExecutor.scheduleAtFixedRate(this::captureFrame, 0, 1000 / fps, TimeUnit.MILLISECONDS);
        }
        catch (RuntimeException ex)
        {
            videoRecording = false;
            enqueue("{\"type\":\"event\",\"tick\":" + tick + ",\"event\":\"video_error\",\"detail\":\""
                + escape(ex.getMessage()) + "\"}");
        }
    }

    private void captureFrame()
    {
        if (!recording || !videoRecording || sessionFolder == null) return;
        try
        {
            Canvas canvas = client.getCanvas();
            if (canvas == null || !canvas.isShowing()) return;
            Rectangle bounds = new Rectangle(canvas.getLocationOnScreen(), canvas.getSize());
            if (bounds.width < 2 || bounds.height < 2) return;
            BufferedImage frame = new Robot().createScreenCapture(bounds);
            drawDebugOverlay(frame);
            long number = frameNumber.incrementAndGet();
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
            String filename = String.format("frame-%06d.jpg", number);
            Path framePath = sessionFolder.resolve("frames").resolve(filename);
            ImageIO.write(frame, "jpg", framePath.toFile());
            synchronized (writerLock)
            {
                if (frameIndexWriter != null)
                {
                    frameIndexWriter.write("{\"frame\":" + number + ",\"elapsedMs\":" + elapsedMs
                        + ",\"tick\":" + tick + ",\"file\":\"frames/" + filename + "\"}");
                    frameIndexWriter.newLine();
                    frameIndexWriter.flush();
                }
            }
        }
        catch (Exception ex)
        {
            videoRecording = false;
            enqueue("{\"type\":\"event\",\"tick\":" + tick + ",\"event\":\"video_error\",\"detail\":\""
                + escape(ex.getMessage()) + "\"}");
            ScheduledExecutorService executor = videoExecutor;
            if (executor != null) executor.shutdown();
        }
    }


    public void setOverlayOptions(boolean tick, boolean player, boolean npcs, boolean projectiles, boolean graphics, boolean coordinates, boolean animations)
    {
        overlayTick = tick; overlayPlayer = player; overlayNpcIds = npcs;
        overlayProjectileIds = projectiles; overlayGraphicIds = graphics;
        overlayCoordinates = coordinates; overlayAnimations = animations;
    }
    public void recordGraphic(int id) { lastGraphicId = id; }
    public void recordProjectile(int id) { lastProjectileId = id; }
    private void drawDebugOverlay(BufferedImage frame)
    {
        List<String> lines = overlayLines;
        if (lines.isEmpty()) return;
        Graphics2D g = frame.createGraphics();
        try
        {
            g.setFont(new Font("SansSerif", Font.BOLD, 13));
            int lineHeight = g.getFontMetrics().getHeight(), width = 0;
            for (String line : lines) width = Math.max(width, g.getFontMetrics().stringWidth(line));
            int pad = 8;
            g.setColor(new Color(0, 0, 0, 185));
            g.fillRoundRect(10, 10, width + pad * 2, lines.size() * lineHeight + pad * 2, 10, 10);
            int baseline = 10 + pad + g.getFontMetrics().getAscent();
            for (String line : lines) { g.setColor(new Color(255, 210, 110)); g.drawString(line, 10 + pad, baseline); baseline += lineHeight; }
        }
        finally { g.dispose(); }
    }

    public void recordTick()
    {
        if (!recording) return;
        StringBuilder json = new StringBuilder(768);
        json.append("{\"type\":\"tick\",\"tick\":").append(++tick)
            .append(",\"elapsedMs\":").append(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos))
            .append(",\"videoFrame\":").append(frameNumber.get());

        Player player = client.getLocalPlayer();
        if (player != null)
        {
            appendActor(json, "player", player.getName(), player.getAnimation(), player.getPoseAnimation(), player.getWorldLocation());
        }

        json.append(",\"npcs\":[");
        boolean first = true;
        for (NPC npc : client.getNpcs())
        {
            if (npc == null) continue;
            if (!first) json.append(',');
            first = false;
            json.append("{\"id\":").append(npc.getId())
                .append(",\"index\":").append(npc.getIndex())
                .append(",\"name\":\"").append(escape(npc.getName())).append('"')
                .append(",\"animation\":").append(npc.getAnimation());
            appendLocation(json, npc.getWorldLocation());
            json.append('}');
        }
        json.append("]}");
        enqueue(json.toString());
        List<String> lines = new ArrayList<>();
        if (overlayTick) lines.add("Game tick: " + tick);
        if (player != null && overlayPlayer)
        {
            lines.add("Player: " + player.getName());
            if (overlayAnimations) lines.add("Player animation: " + player.getAnimation() + " | pose: " + player.getPoseAnimation());
            if (overlayCoordinates && player.getWorldLocation() != null)
            {
                WorldPoint point = player.getWorldLocation();
                lines.add("Player tile: " + point.getX() + ", " + point.getY() + ", plane " + point.getPlane());
            }
        }
        if (overlayGraphicIds && lastGraphicId >= 0) lines.add("Graphic ID: " + lastGraphicId);
        if (overlayProjectileIds && lastProjectileId >= 0) lines.add("Projectile ID: " + lastProjectileId);
        if (overlayNpcIds)
        {
            int shown = 0;
            for (NPC npc : client.getNpcs())
            {
                if (npc == null) continue;
                String line = "NPC " + npc.getName() + " [ID " + npc.getId() + ", index " + npc.getIndex() + "]";
                if (overlayAnimations) line += " anim " + npc.getAnimation();
                if (overlayCoordinates && npc.getWorldLocation() != null)
                {
                    WorldPoint point = npc.getWorldLocation();
                    line += " @ " + point.getX() + "," + point.getY() + ",p" + point.getPlane();
                }
                lines.add(line);
                if (++shown >= 8) break;
            }
        }
        overlayLines = Collections.unmodifiableList(lines);
    }

    private static void appendActor(StringBuilder json, String type, String name, int animation, int pose, WorldPoint point)
    {
        json.append(",\"").append(type).append("\":{\"name\":\"").append(escape(name))
            .append("\",\"animation\":").append(animation).append(",\"pose\":").append(pose);
        appendLocation(json, point);
        json.append('}');
    }

    private static void appendLocation(StringBuilder json, WorldPoint point)
    {
        if (point != null)
        {
            json.append(",\"x\":").append(point.getX()).append(",\"y\":").append(point.getY())
                .append(",\"plane\":").append(point.getPlane());
        }
    }

    public void recordEvent(String eventType, String detail)
    {
        if (!recording) return;
        enqueue("{\"type\":\"event\",\"tick\":" + tick + ",\"elapsedMs\":"
            + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos) + ",\"event\":\""
            + escape(eventType) + "\",\"detail\":\"" + escape(detail) + "\"}");
    }

    private void enqueue(String line)
    {
        ExecutorService executor = writerExecutor;
        if (executor == null || executor.isShutdown()) return;
        try
        {
            executor.execute(() ->
            {
                synchronized (writerLock)
                {
                    if (writer == null) return;
                    try
                    {
                        writer.write(line);
                        writer.newLine();
                        writer.flush();
                    }
                    catch (IOException ex) { recording = false; }
                }
            });
        }
        catch (RejectedExecutionException ignored) { }
    }

    private static String escape(String value)
    {
        if (value == null) return "";
        StringBuilder escaped = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++)
        {
            char c = value.charAt(i);
            switch (c)
            {
                case '"': escaped.append("\\\""); break;
                case '\\': escaped.append("\\\\"); break;
                case '\b': escaped.append("\\b"); break;
                case '\f': escaped.append("\\f"); break;
                case '\n': escaped.append("\\n"); break;
                case '\r': escaped.append("\\r"); break;
                case '\t': escaped.append("\\t"); break;
                default:
                    if (c < 0x20) escaped.append(String.format("\\u%04x", (int) c));
                    else escaped.append(c);
            }
        }
        return escaped.toString();
    }

    public synchronized void stop()
    {
        recording = false;
        videoRecording = false;
        ScheduledExecutorService video = videoExecutor;
        videoExecutor = null;
        if (video != null)
        {
            video.shutdown();
            try { if (!video.awaitTermination(3, TimeUnit.SECONDS)) video.shutdownNow(); }
            catch (InterruptedException ex) { video.shutdownNow(); Thread.currentThread().interrupt(); }
        }
        ExecutorService executor = writerExecutor;
        writerExecutor = null;
        if (executor != null)
        {
            executor.shutdown();
            try
            {
                if (!executor.awaitTermination(10, TimeUnit.SECONDS))
                {
                    executor.shutdownNow();
                    executor.awaitTermination(2, TimeUnit.SECONDS);
                }
            }
            catch (InterruptedException ex) { executor.shutdownNow(); Thread.currentThread().interrupt(); }
        }
        closeWriter();
        exportMp4();
    }

    private void exportMp4()
    {
        if (sessionFolder == null || frameNumber.get() == 0) return;
        try
        {
            SequenceEncoder encoder = SequenceEncoder.createSequenceEncoder(sessionFolder.resolve("recording.mp4").toFile(), videoFps);
            Path frames = sessionFolder.resolve("frames");
            for (long i = 1; i <= frameNumber.get(); i++)
            {
                Path framePath = frames.resolve(String.format("frame-%06d.jpg", i));
                if (!Files.exists(framePath)) continue;
                BufferedImage frame = ImageIO.read(framePath.toFile());
                if (frame != null) encoder.encodeImage(AWTUtil.fromBufferedImage(frame));
            }
            encoder.finish();
        }
        catch (Exception ex)
        {
            try { Files.writeString(sessionFolder.resolve("video-export-error.txt"), ex.toString(), StandardCharsets.UTF_8); }
            catch (IOException ignored) { }
        }
    }

    private void closeWriter()
    {
        synchronized (writerLock)
        {
            try { if (writer != null) { writer.flush(); writer.close(); } } catch (IOException ignored) { }
            try { if (frameIndexWriter != null) { frameIndexWriter.flush(); frameIndexWriter.close(); } } catch (IOException ignored) { }
            writer = null;
            frameIndexWriter = null;
        }
    }

    public boolean isRecording() { return recording; }
    public boolean isVideoRecording() { return videoRecording; }
}
