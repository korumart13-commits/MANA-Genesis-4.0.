package com.mana.motherbuild;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Extracts project ZIPs into a fresh private workspace.
 * No project file is executed by this class.
 */
final class ProjectArchiveManager {
    static final int DEFAULT_MAX_ENTRIES = 20_000;
    static final long DEFAULT_MAX_UNPACKED_BYTES = 512L * 1024L * 1024L;
    static final long DEFAULT_MAX_ENTRY_BYTES = 128L * 1024L * 1024L;

    private ProjectArchiveManager() { }

    static ExtractionResult extractZip(File archive, File destination) throws IOException {
        return extractZip(
            archive,
            destination,
            DEFAULT_MAX_ENTRIES,
            DEFAULT_MAX_UNPACKED_BYTES,
            DEFAULT_MAX_ENTRY_BYTES
        );
    }

    static ExtractionResult extractZip(
        File archive,
        File destination,
        int maxEntries,
        long maxUnpackedBytes,
        long maxEntryBytes
    ) throws IOException {
        if (archive == null || !archive.isFile() || !archive.canRead()) {
            throw new IOException("Архив не найден или недоступен для чтения.");
        }
        if (maxEntries < 1 || maxUnpackedBytes < 1 || maxEntryBytes < 1) {
            throw new IllegalArgumentException("Лимиты распаковки должны быть положительными.");
        }

        File root = destination.getCanonicalFile();
        if (root.exists()) {
            String[] children = root.list();
            if (!root.isDirectory() || (children != null && children.length > 0)) {
                throw new IOException("Рабочая папка уже существует и не пуста.");
            }
        } else if (!root.mkdirs() && !root.isDirectory()) {
            throw new IOException("Не удалось создать рабочую папку проекта.");
        }

        String rootPath = root.getCanonicalPath() + File.separator;
        Set<String> seenPaths = new HashSet<>();
        int entries = 0;
        int files = 0;
        long totalBytes = 0;

        try (ZipInputStream input = new ZipInputStream(
                 new BufferedInputStream(new FileInputStream(archive)))) {
            ZipEntry entry;
            byte[] buffer = new byte[16 * 1024];

            while ((entry = input.getNextEntry()) != null) {
                entries++;
                if (entries > maxEntries) {
                    throw new IOException("В архиве слишком много элементов.");
                }

                String name = normalizeEntryName(entry.getName());
                if (name.isEmpty()) {
                    input.closeEntry();
                    continue;
                }
                if (!seenPaths.add(name)) {
                    throw new IOException("В архиве повторяется путь: " + name);
                }

                File output = new File(root, name).getCanonicalFile();
                if (!output.getPath().startsWith(rootPath)) {
                    throw new IOException("Архив содержит путь за пределами проекта.");
                }

                if (entry.isDirectory()) {
                    if (!output.exists() && !output.mkdirs()) {
                        throw new IOException("Не удалось создать папку проекта.");
                    }
                    if (!output.isDirectory()) {
                        throw new IOException("В архиве конфликтуют файл и папка.");
                    }
                    input.closeEntry();
                    continue;
                }

                File parent = output.getParentFile();
                if (parent == null || (!parent.exists() && !parent.mkdirs())) {
                    throw new IOException("Не удалось создать папку для файла проекта.");
                }
                if (!parent.isDirectory() || output.exists()) {
                    throw new IOException("В архиве конфликтуют пути файлов.");
                }

                long entryBytes = 0;
                try (BufferedOutputStream fileOutput = new BufferedOutputStream(new FileOutputStream(output))) {
                    int read;
                    while ((read = input.read(buffer)) != -1) {
                        entryBytes += read;
                        totalBytes += read;
                        if (entryBytes > maxEntryBytes) {
                            throw new IOException("Один файл в архиве превышает допустимый размер.");
                        }
                        if (totalBytes > maxUnpackedBytes) {
                            throw new IOException("Распакованный проект превышает допустимый размер.");
                        }
                        fileOutput.write(buffer, 0, read);
                    }
                }
                files++;
                input.closeEntry();
            }
        } catch (IOException | RuntimeException error) {
            deleteRecursively(root);
            if (error instanceof IOException) throw (IOException) error;
            throw new IOException("Не удалось безопасно распаковать архив.", error);
        }

        if (files == 0) {
            deleteRecursively(root);
            throw new IOException("В архиве не найдено файлов проекта.");
        }
        return new ExtractionResult(entries, files, totalBytes);
    }

    private static String normalizeEntryName(String rawName) throws IOException {
        if (rawName == null || rawName.indexOf('\0') >= 0) {
            throw new IOException("В архиве обнаружено некорректное имя файла.");
        }

        String name = rawName.replace('\\', '/');
        if (name.startsWith("/") || name.matches("^[A-Za-z]:.*")) {
            throw new IOException("Архив содержит абсолютный путь.");
        }

        String[] parts = name.split("/", -1);
        for (String part : parts) {
            if (".".equals(part) || "..".equals(part)) {
                throw new IOException("Архив содержит небезопасный путь.");
            }
            for (int i = 0; i < part.length(); i++) {
                if (Character.isISOControl(part.charAt(i))) {
                    throw new IOException("В архиве обнаружено имя файла с управляющими символами.");
                }
            }
        }
        while (name.endsWith("/")) {
            name = name.substring(0, name.length() - 1);
        }
        if (name.isEmpty()) return "";
        return name;
    }

    static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) deleteRecursively(child);
            }
        }
        // Best effort: callers only pass paths inside this app's private storage.
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    static final class ExtractionResult {
        final int entries;
        final int files;
        final long unpackedBytes;

        ExtractionResult(int entries, int files, long unpackedBytes) {
            this.entries = entries;
            this.files = files;
            this.unpackedBytes = unpackedBytes;
        }
    }
}
