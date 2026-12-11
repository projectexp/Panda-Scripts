package com.reasonps.plugin;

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
import java.util.concurrent.TimeUnit;
import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.coords.WorldPoint;

/**
 * Records a lightweight, tick-synchronised encounter log for later analysis.
 * Game state is sampled on the client thread; disk writes happen on a worker.
 */
public class TimelineRecorder
{
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private final Client client;
    private final Object writerLock = new Object();
    private ExecutorService writerExecutor;
    private BufferedWriter writer;
    private volatile boolean recording;
    private volatile long tick;

    public TimelineRecorder(Client client)
    {
        this.client = client;
    }

    public synchronized void start()
    {
        if (recording)
        {
            return;
        }

        try
        {
            Path folder = Paths.get(System.getProperty("user.home"), ".reason", "panda-scripts", "recordings");
            Files.createDirectories(folder);
            String filename = "encounter-" + LocalDateTime.now().format(FILE_TIME) + ".jsonl";
            writer = Files.newBufferedWriter(folder.resolve(filename), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            writerExecutor = Executors.newSingleThreadExecutor(r ->
            {
                Thread thread = new Thread(r, "ReasonPS-Timeline-Writer");
                thread.setDaemon(true);
                return thread;
            });
            tick = 0;
            recording = true;
            enqueue("{\"type\":\"session\",\"format\":1,\"started\":\"" + LocalDateTime.now() + "\"}");
        }
        catch (IOException ex)
        {
            recording = false;
            closeWriter();
        }
    }

    public void recordTick()
    {
        if (!recording)
        {
            return;
        }

        StringBuilder json = new StringBuilder(512);
        json.append("{\"type\":\"tick\",\"tick\":").append(++tick);

        Player player = client.getLocalPlayer();
        if (player != null)
        {
            appendActor(json, "player", player.getName(), player.getAnimation(), player.getWorldLocation());
        }

        json.append(",\"npcs\":[");
        boolean first = true;
        for (NPC npc : client.getNpcs())
        {
            if (!first)
            {
                json.append(',');
            }
            first = false;
            json.append("{\"id\":").append(npc.getId());
            json.append(",\"name\":\"").append(escape(npc.getName())).append('"');
            json.append(",\"animation\":").append(npc.getAnimation());
            appendLocation(json, npc.getWorldLocation());
            json.append('}');
        }
        json.append("]}");
        enqueue(json.toString());
    }

    private static void appendActor(StringBuilder json, String type, String name, int animation, WorldPoint point)
    {
        json.append(",\"").append(type).append("\":{");
        json.append("\"name\":\"").append(escape(name)).append('"');
        json.append(",\"animation\":").append(animation);
        appendLocation(json, point);
        json.append('}');
    }

    private static void appendLocation(StringBuilder json, WorldPoint point)
    {
        if (point != null)
        {
            json.append(",\"x\":").append(point.getX());
            json.append(",\"y\":").append(point.getY());
            json.append(",\"plane\":").append(point.getPlane());
        }
    }

    public void recordEvent(String eventType, String detail)
    {
        if (!recording)
        {
            return;
        }
        enqueue("{\"type\":\"event\",\"tick\":" + tick + ",\"event\":\"" + escape(eventType)
            + "\",\"detail\":\"" + escape(detail) + "\"}");
    }

    private void enqueue(String line)
    {
        ExecutorService executor = writerExecutor;
        if (executor == null || executor.isShutdown())
        {
            return;
        }

        try
        {
            executor.execute(() ->
            {
                synchronized (writerLock)
                {
                    if (writer == null)
                    {
                        return;
                    }
                    try
                    {
                        writer.write(line);
                        writer.newLine();
                    }
                    catch (IOException ex)
                    {
                        recording = false;
                    }
                }
            });
        }
        catch (RejectedExecutionException ignored)
        {
            // Shutdown can race with the final event arriving from the client event bus.
        }
    }

    private static String escape(String value)
    {
        if (value == null)
        {
            return "";
        }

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
                    if (c < 0x20)
                    {
                        escaped.append(String.format("\\u%04x", (int) c));
                    }
                    else
                    {
                        escaped.append(c);
                    }
            }
        }
        return escaped.toString();
    }

    public synchronized void stop()
    {
        recording = false;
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
            catch (InterruptedException ex)
            {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
        closeWriter();
    }

    private void closeWriter()
    {
        synchronized (writerLock)
        {
            if (writer != null)
            {
                try
                {
                    writer.flush();
                    writer.close();
                }
                catch (IOException ignored)
                {
                    // Best-effort close during plugin shutdown.
                }
                writer = null;
            }
        }
    }

    public boolean isRecording()
    {
        return recording;
    }
}
