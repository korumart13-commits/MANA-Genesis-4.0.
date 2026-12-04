package com.mana.motherbuild;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ProjectAnalyzerTest {
    @Rule public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void detectsAndroidGradleProjectInsideSingleRootFolder() throws Exception {
        File project = new File(temporaryFolder.getRoot(), "sample");
        assertTrue(project.mkdirs());
        write(new File(project, "settings.gradle.kts"), "rootProject.name = \"Demo\"");
        write(new File(project, "app/build.gradle.kts"), "plugins { id(\"com.android.application\") }");
        write(new File(project, "app/src/main/AndroidManifest.xml"), "<manifest/>");

        ProjectAnalyzer.Analysis result = ProjectAnalyzer.analyze(temporaryFolder.getRoot());

        assertEquals("Android-приложение", result.type);
        assertEquals("Gradle + Android SDK", result.builder);
        assertTrue(result.report().contains("Сборка не запускалась"));
    }

    @Test
    public void detectsNodeWebProjectAndBuildScript() throws Exception {
        File project = temporaryFolder.getRoot();
        write(new File(project, "package.json"), "{\"scripts\":{\"build\":\"vite build\"}}");
        write(new File(project, "index.html"), "<html></html>");
        write(new File(project, "package-lock.json"), "{}");

        ProjectAnalyzer.Analysis result = ProjectAnalyzer.analyze(project);

        assertEquals("Веб-проект (Node.js)", result.type);
        assertEquals("npm run build", result.suggestedCommand);
    }

    @Test
    public void detectsPythonProject() throws Exception {
        write(new File(temporaryFolder.getRoot(), "pyproject.toml"), "[project]");
        ProjectAnalyzer.Analysis result = ProjectAnalyzer.analyze(temporaryFolder.getRoot());
        assertEquals("Проект Python", result.type);
    }

    @Test
    public void detectsGodotProject() throws Exception {
        write(new File(temporaryFolder.getRoot(), "project.godot"), "config_version=5");
        ProjectAnalyzer.Analysis result = ProjectAnalyzer.analyze(temporaryFolder.getRoot());
        assertEquals("Игра Godot", result.type);
    }

    private void write(File file, String text) throws Exception {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) assertTrue(parent.mkdirs());
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }
}
