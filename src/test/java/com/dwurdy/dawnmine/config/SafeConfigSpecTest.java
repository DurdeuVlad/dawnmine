package com.dwurdy.dawnmine.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.loading.FMLConfig;
import net.minecraftforge.fml.loading.FMLPaths;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SafeConfigSpecTest {
    @TempDir
    Path folder;
    private Path file;
    private ForgeConfigSpec.IntValue health;
    private ForgeConfigSpec.IntValue crew;
    private SafeConfigSpec spec;

    @BeforeEach
    void defineSettings() {
        file = folder.resolve("settings.toml");
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder().push("foreman");
        health = builder.defineInRange("health", 300, 1, 1000);
        crew = builder.defineInRange("crew", 6, 0, 20);
        spec = new SafeConfigSpec(builder.pop().build());
    }

    @Test
    void anOlderFileGetsTheNewSettingsAndKeepsItsOwn() throws IOException {
        load("[foreman]\nhealth = 777\n");

        assertEquals(777, health.get());
        assertEquals(6, crew.get());
        assertTrue(Files.readString(file).contains("crew = 6"));
        assertNoLeftovers();
    }

    @Test
    void aChangedSettingIsSavedAndKeepsTheOthers() throws IOException {
        load("[foreman]\nhealth = 777\n");
        spec.set(crew, 9);

        assertEquals(9, crew.get());
        assertEquals(777, health.get());
        assertTrue(Files.readString(file).contains("health = 777"));
        assertTrue(Files.readString(file).contains("crew = 9"));
        assertNoLeftovers();
    }

    @Test
    void aSettingChangedInTheFileJustBeforeACommandIsKept() throws IOException {
        load("[foreman]\nhealth = 777\n");
        Files.writeString(file, Files.readString(file).replace("777", "500"));
        spec.set(crew, 9);

        assertEquals(500, health.get());
        assertEquals(9, crew.get());
    }

    @Test
    void anEmptiedFileIsReadAgainInsteadOfBeingReset() throws Exception {
        CommentedFileConfig loaded = load("[foreman]\nhealth = 777\n");
        String edited = Files.readString(file).replace("777", "500");
        Files.writeString(file, "");
        loaded.load();

        CompletableFuture<Boolean> correct = CompletableFuture.supplyAsync(() -> spec.isCorrect(loaded));
        CompletableFuture<Void> change = CompletableFuture.runAsync(spec::acceptChange);
        Thread.sleep(100);
        assertFalse(correct.isDone());
        assertEquals(777, health.get());
        Files.writeString(file, edited);

        assertTrue(correct.get());
        change.get();
        assertEquals(500, health.get());
        assertEquals(edited, Files.readString(file));
    }

    @Test
    void aFileThatStaysEmptyGetsTheSettingsInUseBack() throws IOException {
        CommentedFileConfig loaded = load("[foreman]\nhealth = 777\ncrew = 9\n");
        String before = Files.readString(file);
        Files.writeString(file, "");
        loaded.load();

        assertTrue(spec.isCorrect(loaded));
        spec.acceptChange();
        assertEquals(777, health.get());
        assertEquals(before, Files.readString(file));
    }

    @Test
    void anEditJustBeforeTheWorldClosesSurvivesForgesSave() throws IOException {
        CommentedFileConfig loaded = load("[foreman]\nhealth = 777\ncrew = 9\n");
        Files.writeString(file, Files.readString(file).replace("777", "500"));
        spec.acceptLastChange();
        loaded.save();

        assertTrue(Files.readString(file).contains("health = 500"));
        assertTrue(Files.readString(file).contains("crew = 9"));
    }

    @Test
    void aFileEmptiedJustBeforeTheWorldClosesGetsTheSettingsInUseBack() throws IOException {
        CommentedFileConfig loaded = load("[foreman]\nhealth = 777\ncrew = 9\n");
        String before = Files.readString(file);
        Files.writeString(file, "# only a comment\n");
        spec.acceptLastChange();
        loaded.save();

        assertEquals(before, Files.readString(file));
    }

    @Test
    void aMistakeOnARunningServerDoesNotResetWhatFollowsIt() throws IOException {
        CommentedFileConfig loaded = load("[foreman]\nhealth = 777\ncrew = 9\n");
        String mistake = Files.readString(file).replace("777", "= 500");
        Files.writeString(file, mistake);

        assertTrue(spec.isCorrect(emptied(loaded)));
        spec.acceptChange();
        assertEquals(777, health.get());
        assertEquals(9, crew.get());
        assertEquals(mistake, Files.readString(file));
    }

    /** What Forge holds when it read the file while an editor had only emptied it. */
    private static CommentedFileConfig emptied(CommentedFileConfig loaded) {
        loaded.clear();
        return loaded;
    }

    @Test
    void aFileWithAMistakeIsKeptBesideTheSettingsInUse() throws IOException {
        FMLPaths.loadAbsolutePaths(folder.resolve("game")); // Forge's backup needs to know the game folder.
        FMLConfig.load();
        CommentedFileConfig loaded = load("[foreman]\nhealth = 777\ncrew = 9\n");
        String before = Files.readString(file);
        String mistake = before.replace("777", "= 500");
        Files.writeString(file, mistake);
        spec.acceptLastChange();
        loaded.save();

        assertEquals(before, Files.readString(file));
        assertEquals(mistake, Files.readString(folder.resolve("settings-1.toml.bak")));
    }

    private void assertNoLeftovers() throws IOException {
        try (var files = Files.list(folder)) {
            assertEquals(List.of(file), files.toList());
        }
    }

    private CommentedFileConfig load(String toml) throws IOException {
        Files.writeString(file, toml);
        CommentedFileConfig loaded = CommentedFileConfig.builder(file).sync().preserveInsertionOrder().build();
        loaded.load();
        spec.acceptConfig(loaded);
        return loaded;
    }
}
