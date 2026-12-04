package com.mana.motherbuild;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Read-only project recognizer. It never executes project scripts or binaries.
 */
final class ProjectAnalyzer {
    private static final int MAX_FILES = 5000;
    private static final int MAX_DEPTH = 10;
    private static final int MAX_TEXT_BYTES = 1024 * 1024;

    private ProjectAnalyzer() { }

    static Analysis analyze(File workspace) {
        File root = normalizeRoot(workspace);
        List<String> files = new ArrayList<>();
        collect(root, root, files, 0);
        Collections.sort(files);

        boolean android = contains(files, "settings.gradle")
            || contains(files, "settings.gradle.kts");
        android = android && (
            contains(files, "app/build.gradle")
            || contains(files, "app/build.gradle.kts")
            || contains(files, "build.gradle")
            || contains(files, "build.gradle.kts")
        );

        boolean godot = contains(files, "project.godot");
        boolean unity = containsPrefix(files, "Assets/")
            && containsPrefix(files, "ProjectSettings/");
        boolean node = contains(files, "package.json");
        boolean python = contains(files, "pyproject.toml")
            || contains(files, "requirements.txt")
            || contains(files, "Pipfile");
        boolean cmake = contains(files, "CMakeLists.txt");
        boolean staticWeb = contains(files, "index.html");

        String type;
        String builder;
        String entry;
        String command;
        List<String> findings = new ArrayList<>();

        if (android) {
            type = "Android-приложение";
            builder = "Gradle + Android SDK";
            entry = first(files, "app/src/main/AndroidManifest.xml", "app/build.gradle", "app/build.gradle.kts");
            command = hasAny(files, "gradlew", "gradlew.bat")
                ? "./gradlew assembleDebug"
                : "gradle assembleDebug";
            if (!hasAny(files, "gradlew", "gradlew.bat")) {
                findings.add("В проекте не найден Gradle Wrapper: сборщику понадобится совместимая версия Gradle.");
            }
            if (!contains(files, "app/src/main/AndroidManifest.xml")) {
                findings.add("Не найден AndroidManifest.xml в модуле app.");
            }
            if (!contains(files, "local.properties")) {
                findings.add("Локальные пути SDK не включены в архив — исполнитель должен настроить Android SDK самостоятельно.");
            }
        } else if (godot) {
            type = "Игра Godot";
            builder = "Godot Engine";
            entry = "project.godot";
            command = "Godot headless export";
            findings.add("Для экспорта потребуется установленная версия Godot и шаблоны экспорта.");
        } else if (unity) {
            type = "Игра Unity";
            builder = "Unity Editor";
            entry = "ProjectSettings/";
            command = "Unity batchmode build";
            findings.add("Для сборки потребуются Unity Editor, лицензия и целевой модуль платформы.");
        } else if (node) {
            type = staticWeb ? "Веб-проект (Node.js)" : "Проект Node.js";
            builder = "Node.js + npm";
            entry = "package.json";
            String manifest = readBounded(new File(root, "package.json"));
            boolean hasBuild = manifest != null && manifest.matches("(?s).*\"build\"\\s*:.*");
            command = hasBuild ? "npm run build" : "npm install (build script не найден)";
            if (!hasBuild) findings.add("В package.json не найден сценарий build.");
            if (!hasAny(files, "package-lock.json", "npm-shrinkwrap.json", "yarn.lock", "pnpm-lock.yaml")) {
                findings.add("Файл фиксации версий зависимостей не найден.");
            }
        } else if (python) {
            type = "Проект Python";
            builder = "Python + pip/venv";
            entry = first(files, "pyproject.toml", "requirements.txt", "Pipfile");
            command = "pytest (если тесты настроены)";
            if (!containsPrefix(files, "tests/")) findings.add("Папка tests/ не найдена.");
        } else if (cmake) {
            type = "Нативный проект C/C++";
            builder = "CMake + C/C++ compiler";
            entry = "CMakeLists.txt";
            command = "cmake -S . -B build && cmake --build build";
        } else if (staticWeb) {
            type = "Статический сайт";
            builder = "HTML/CSS/JavaScript";
            entry = "index.html";
            command = "Сборка не требуется для базового просмотра";
        } else {
            type = "Неизвестный или смешанный проект";
            builder = "Требуется определить инструменты";
            entry = files.isEmpty() ? "Файлы не найдены" : files.get(0);
            command = "Не запускать до определения безопасной среды";
            findings.add("Тип проекта не распознан автоматически.");
        }

        findings.add("Исходники проверены только чтением; команды и файлы проекта не запускались.");
        findings.add("Автоматическая компиляция будет доступна после подключения изолированного исполнителя.");

        return new Analysis(
            type,
            builder,
            entry,
            command,
            files.size(),
            root.getName(),
            findings,
            files.size() >= MAX_FILES
        );
    }

    private static File normalizeRoot(File workspace) {
        if (workspace == null || !workspace.isDirectory()) return workspace;
        File[] children = workspace.listFiles();
        if (children != null && children.length == 1 && children[0].isDirectory()) {
            return children[0];
        }
        return workspace;
    }

    private static void collect(File root, File current, List<String> files, int depth) {
        if (current == null || depth > MAX_DEPTH || files.size() >= MAX_FILES) return;
        File[] children = current.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (files.size() >= MAX_FILES) return;
            if (child.isDirectory()) {
                collect(root, child, files, depth + 1);
            } else if (child.isFile()) {
                String relative = root.toURI().relativize(child.toURI()).getPath();
                if (relative != null && !relative.isEmpty()) files.add(relative.replace('\\', '/'));
            }
        }
    }

    private static boolean contains(List<String> files, String path) {
        return files.contains(path);
    }

    private static boolean containsPrefix(List<String> files, String prefix) {
        for (String file : files) if (file.startsWith(prefix)) return true;
        return false;
    }

    private static boolean hasAny(List<String> files, String... paths) {
        for (String path : paths) if (files.contains(path)) return true;
        return false;
    }

    private static String first(List<String> files, String... paths) {
        for (String path : paths) if (files.contains(path)) return path;
        return paths.length == 0 ? "" : paths[0];
    }

    private static String readBounded(File file) {
        if (file == null || !file.isFile() || file.length() > MAX_TEXT_BYTES) return null;
        StringBuilder text = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
            new FileInputStream(file), StandardCharsets.UTF_8))) {
            char[] buffer = new char[4096];
            int read;
            while ((read = reader.read(buffer)) != -1) text.append(buffer, 0, read);
            return text.toString();
        } catch (Exception ignored) {
            return null;
        }
    }

    static final class Analysis {
        final String type;
        final String builder;
        final String entry;
        final String suggestedCommand;
        final int fileCount;
        final String rootFolder;
        final List<String> findings;
        final boolean fileLimitReached;

        Analysis(String type, String builder, String entry, String suggestedCommand,
                 int fileCount, String rootFolder, List<String> findings, boolean fileLimitReached) {
            this.type = type;
            this.builder = builder;
            this.entry = entry;
            this.suggestedCommand = suggestedCommand;
            this.fileCount = fileCount;
            this.rootFolder = rootFolder;
            this.findings = findings;
            this.fileLimitReached = fileLimitReached;
        }

        String report() {
            StringBuilder output = new StringBuilder();
            output.append("Тип проекта: ").append(type).append('\n');
            output.append("Среда сборки: ").append(builder).append('\n');
            output.append("Корневая папка: ").append(rootFolder).append('\n');
            output.append("Файлов обнаружено: ").append(fileCount).append('\n');
            output.append("Основной файл: ").append(entry).append('\n');
            output.append("Предполагаемая команда для исполнителя: ").append(suggestedCommand).append('\n');
            output.append("\nПроверки:\n");
            for (String finding : findings) output.append("• ").append(finding).append('\n');
            if (fileLimitReached) output.append("• Достигнут предел предварительного анализа файлов.\n");
            output.append("\nСтатус: PROJECT_RECEIVED_AND_ANALYZED. Сборка не запускалась.\n");
            return output.toString();
        }
    }
}
