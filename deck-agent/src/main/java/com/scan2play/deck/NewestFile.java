package com.scan2play.deck;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The newest file with an extension in some folders: VirtualDJ's day, Serato's session. Of all of them, not of the first that has
 * one: an old install's history may stay in one folder (the registry's HomeFolder, the Documents) while tonight's is written in another.
 */
final class NewestFile {

    private NewestFile() {
    }

    static Optional<Path> in(List<Path> folders, String extension) throws IOException {
        Path newest = null;
        FileTime newestTime = null;
        for (Path folder : folders) {
            if (!Files.isDirectory(folder)) {
                continue;
            }
            try (DirectoryStream<Path> files = Files.newDirectoryStream(folder)) {
                for (Path file : files) {
                    if (!Files.isRegularFile(file) || !file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(extension)) {
                        continue;
                    }
                    FileTime time = Files.getLastModifiedTime(file);
                    if (newest == null || time.compareTo(newestTime) > 0) {
                        newest = file;
                        newestTime = time;
                    }
                }
            }
        }
        return Optional.ofNullable(newest);
    }

    /** When a program last wrote its SQLite database: the journal ({@code -wal}) changes with each song, the file itself less often. */
    static FileTime databaseWrittenAt(Path database) {
        try {
            Path journal = database.resolveSibling(database.getFileName() + "-wal");
            FileTime file = Files.getLastModifiedTime(database);
            if (Files.isRegularFile(journal)) {
                FileTime wal = Files.getLastModifiedTime(journal);
                return wal.compareTo(file) > 0 ? wal : file;
            }
            return file;
        } catch (IOException e) {
            return FileTime.fromMillis(0);
        }
    }

    static String version(Path file) throws IOException {
        return file + "|" + Files.getLastModifiedTime(file).toMillis() + "|" + Files.size(file);
    }
}
