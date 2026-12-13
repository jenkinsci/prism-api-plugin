package io.jenkins.plugins.prism;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * File operations of the {@link SourceStore} that are safe if several threads write to the same folder: files are
 * written to a temporary file first and moved atomically to the target afterward.
 *
 * @author Ullrich Hafner
 */
final class AtomicFiles {
    private AtomicFiles() {
        // prevents instantiation
    }

    /**
     * Moves the file to the target, the first file wins: if the target already exists (stored by another thread), the
     * file is not moved.
     *
     * @param source
     *         the file to move
     * @param target
     *         the target
     *
     * @throws IOException
     *         if the file can't be moved
     */
    static void moveIfAbsent(final Path source, final Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (FileAlreadyExistsException exception) {
            // another thread was faster, the first file wins
        } catch (AtomicMoveNotSupportedException exception) {
            try {
                Files.move(source, target);
            } catch (FileAlreadyExistsException ignored) {
                // another thread was faster, the first file wins
            }
        }
    }

    /**
     * Replaces the target with the specified file.
     *
     * @param source
     *         the file to move
     * @param target
     *         the target
     *
     * @throws IOException
     *         if the file can't be moved
     */
    static void replace(final Path source, final Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Deletes the specified folder if it is empty.
     *
     * @param folder
     *         the folder to delete
     */
    static void deleteFolderIfEmpty(final Path folder) {
        try (var children = Files.list(folder)) {
            if (children.findAny().isEmpty()) {
                Files.deleteIfExists(folder);
            }
        } catch (IOException ignored) {
            // keep the folder
        }
    }

    /**
     * Deletes the specified file, errors are ignored.
     *
     * @param file
     *         the file to delete
     */
    static void delete(final Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // ignore
        }
    }
}
