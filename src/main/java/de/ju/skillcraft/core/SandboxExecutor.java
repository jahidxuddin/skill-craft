package de.ju.skillcraft.core;

import de.ju.skillcraft.plugin.SkillPlugin;

import java.util.Map;
import java.util.concurrent.*;

public class SandboxExecutor implements AutoCloseable {
    private final ExecutorService virtualThreadPool;
    private final long timeoutSeconds;

    public SandboxExecutor(long timeoutSeconds) {
        this.virtualThreadPool = Executors.newVirtualThreadPerTaskExecutor();
        this.timeoutSeconds = timeoutSeconds;
    }

    public Map<String, Object> executeSafely(SkillPlugin plugin, Map<String, Object> args) {
        if (plugin == null) {
            return Map.of("status", "error", "message", "Plugin wurde nicht gefunden (null).");
        }

        Future<Map<String, Object>> future = virtualThreadPool.submit(() -> {
            Map<String, Object> safeArgs = (args != null) ? args : Map.of();
            return plugin.execute(safeArgs);
        });

        try {
            Map<String, Object> result = future.get(timeoutSeconds, TimeUnit.SECONDS);
            return (result != null) ? result : Map.of("status", "success", "output", "Keine Rückgabedaten.");
        } catch (TimeoutException e) {
            future.cancel(true);
            return Map.of("status", "error", "errorType", "TIMEOUT", "message", "Das Plugin '" + plugin.getName() + "' hat das Zeitlimit von " + timeoutSeconds + " Sekunden überschritten und wurde abgebrochen.");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            return Map.of("status", "error", "errorType", cause.getClass().getSimpleName(), "message", "Fehler bei der Ausführung von '" + plugin.getName() + "': " + cause.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            return Map.of("status", "error", "errorType", "INTERRUPTED", "message", "Die Ausführung wurde unterbrochen.");
        }
    }

    @Override
    public void close() {
        virtualThreadPool.shutdownNow();
    }
}