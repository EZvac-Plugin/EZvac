package com.github.blade.hvac.service;

import com.github.blade.hvac.config.HvacSettings;
import com.github.blade.hvac.model.BlockKey;
import com.github.blade.hvac.model.Thermometer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** What reaches hvac.yml when a save in the background is late, never starts, fails or is refused. */
class RegistrySaveOrderTest {
    private static final UUID WORLD = UUID.fromString("0b6c3f0e-6a77-4f3e-9d6b-2f1c9a7e4d10");

    @TempDir Path folder;
    /** Background work, held until a test runs it. */
    private final Deque<Runnable> waiting = new ArrayDeque<>();
    private boolean refuse;
    private HvacRegistry registry;

    @BeforeEach
    void setUp() {
        Logger quiet = Logger.getAnonymousLogger();
        quiet.setUseParentHandlers(false);
        registry = new HvacRegistry(new HvacRegistry.Host() {
            @Override public File dataFolder() { return folder.toFile(); }
            @Override public Logger logger() { return quiet; }
            @Override public boolean isEnabled() { return true; }
            @Override public void runAsync(Runnable task) {
                if (refuse) throw new IllegalStateException("disabling");
                waiting.add(task);
            }
        }, HvacSettings.defaults());
        registry.load();
        registry.markDirty();
        registry.save(true);
    }

    private void add(String label, int x) {
        registry.addThermometer(new Thermometer(new BlockKey(WORLD, x, 64, 0), label, Thermometer.Reads.TEMPERATURE));
    }

    private boolean saved(String label) throws IOException {
        return Files.readString(folder.resolve("hvac.yml")).contains(label);
    }

    @Test
    void aStopWritesWhatABackgroundSaveNeverGotTo() throws IOException {
        add("Porch", 1);
        registry.save(false);
        assertFalse(saved("Porch"), "still waiting in the background");
        registry.save(true);
        assertTrue(saved("Porch"));
    }

    @Test
    void aLateBackgroundSaveNeverReplacesANewerOne() throws IOException {
        add("Porch", 1);
        registry.save(false);
        add("Attic", 2);
        registry.save(true);
        waiting.remove().run();
        assertTrue(saved("Attic"));
    }

    @Test
    void aFailedBackgroundSaveIsTriedAgainThoughNothingChanged() throws IOException {
        add("Porch", 1);
        registry.save(false);
        Path blocked = Files.createDirectories(folder.resolve("hvac.yml.tmp").resolve("inside"));
        waiting.remove().run();
        assertFalse(saved("Porch"));
        Files.delete(blocked);
        Files.delete(blocked.getParent());
        registry.save(false);
        waiting.remove().run();
        assertTrue(saved("Porch"));
    }

    @Test
    void aRefusedBackgroundSaveIsWrittenAtOnceAndLaterOnesStillRun() throws IOException {
        add("Porch", 1);
        refuse = true;
        registry.save(false);
        assertTrue(saved("Porch"));
        refuse = false;
        add("Attic", 2);
        registry.save(false);
        assertEquals(1, waiting.size());
    }

    @Test
    void nothingChangedAndNothingOwedWritesNothing() {
        registry.save(false);
        assertTrue(waiting.isEmpty());
    }
}
