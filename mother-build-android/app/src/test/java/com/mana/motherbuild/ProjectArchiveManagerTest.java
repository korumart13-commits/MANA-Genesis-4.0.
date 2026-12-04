package com.mana.motherbuild;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ProjectArchiveManagerTest {
    @Rule public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void extractsNormalProjectFilesIntoWorkspace() throws Exception {
        File archive = zip(
            entry("README.md", "sample project"),
            entry("src/main.txt", "hello")
        );
        File workspace = new File(temporaryFolder.getRoot(), "workspace");

        ProjectArchiveManager.ExtractionResult result =
            ProjectArchiveManager.extractZip(archive, workspace);

        assertEquals(2, result.files);
        assertEquals("sample project", read(new File(workspace, "README.md")));
        assertEquals("hello", read(new File(workspace, "src/main.txt")));
    }

    @Test
    public void rejectsParentDirectoryTraversalAndCleansWorkspace() throws Exception {
        File archive = zip(
            entry("safe.txt", "safe"),
            entry("../outside.txt", "escape")
        );
        File workspace = new File(temporaryFolder.getRoot(), "workspace");

        try {
            ProjectArchiveManager.extractZip(archive, workspace);
            fail("Archive traversal should be rejected");
        } catch (java.io.IOException expected) {
            assertFalse(new File(temporaryFolder.getRoot(), "outside.txt").exists());
            assertFalse(workspace.exists());
        }
    }

    @Test
    public void rejectsWindowsAbsolutePaths() throws Exception {
        File archive = zip(entry("C:\\\\temp\\\\outside.txt", "escape"));
        File workspace = new File(temporaryFolder.getRoot(), "workspace");

        try {
            ProjectArchiveManager.extractZip(archive, workspace);
            fail("Windows absolute path should be rejected");
        } catch (java.io.IOException expected) {
            assertFalse(workspace.exists());
        }
    }

    @Test
    public void rejectsTooManyFiles() throws Exception {
        File archive = zip(
            entry("a.txt", "a"),
            entry("b.txt", "b")
        );
        File workspace = new File(temporaryFolder.getRoot(), "workspace");

        try {
            ProjectArchiveManager.extractZip(archive, workspace, 1, 1024, 1024);
            fail("Entry limit should be enforced");
        } catch (java.io.IOException expected) {
            assertFalse(workspace.exists());
        }
    }

    @Test
    public void rejectsOversizedExpandedContent() throws Exception {
        File archive = zip(entry("large.txt", "1234567890"));
        File workspace = new File(temporaryFolder.getRoot(), "workspace");

        try {
            ProjectArchiveManager.extractZip(archive, workspace, 10, 5, 20);
            fail("Expanded size limit should be enforced");
        } catch (java.io.IOException expected) {
            assertFalse(workspace.exists());
        }
    }

    private File zip(ZipEntryData... entries) throws Exception {
        File archive = temporaryFolder.newFile("project-" + System.nanoTime() + ".zip");
        try (ZipOutputStream output = new ZipOutputStream(new FileOutputStream(archive))) {
            for (ZipEntryData data : entries) {
                output.putNextEntry(new ZipEntry(data.name));
                output.write(data.content.getBytes(StandardCharsets.UTF_8));
                output.closeEntry();
            }
        }
        return archive;
    }

    private ZipEntryData entry(String name, String content) {
        return new ZipEntryData(name, content);
    }

    private String read(File file) throws Exception {
        byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static final class ZipEntryData {
        final String name;
        final String content;
        ZipEntryData(String name, String content) {
            this.name = name;
            this.content = content;
        }
    }
}
