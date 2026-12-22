package io.jenkins.plugins.prism;

import edu.hm.hafner.util.PathUtil;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;
import java.util.regex.Pattern;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;

/**
 * Validates the paths and the metadata that are provided by the agent, and computes the names of the stored files.
 * The agent is not trusted: the names of the files in the build folder are always computed on the controller.
 *
 * @author Ullrich Hafner
 */
final class StorePaths {
    private static final String EXTENSION = ".gz";
    private static final int MAX_PATH_LENGTH = 4096;
    private static final int MAX_METADATA_LENGTH = 512;
    private static final Pattern CONTROL_CHARACTERS = Pattern.compile("\\p{Cntrl}");
    private static final Pattern WINDOWS_DRIVE = Pattern.compile("^[a-zA-Z]:/.*");
    private static final PathUtil PATH_UTIL = new PathUtil();
    private static final String SLASH = "/";

    private StorePaths() {
        // prevents instantiation
    }

    /**
     * Checks a path that has been provided by the agent. The path must not contain control characters, backslashes,
     * or relative segments ({@code .} or {@code ..}). Absolute paths must be part of a permitted source directory.
     *
     * @param path
     *         the path to check
     * @param permittedDirectories
     *         the permitted absolute source directories
     *
     * @return {@code true} if the path is valid
     */
    static boolean isValidPath(final String path, final Set<String> permittedDirectories) {
        if (!hasValidCharacters(path)) {
            return false;
        }
        var isAbsolute = path.startsWith(SLASH) || WINDOWS_DRIVE.matcher(path).matches();
        if (!hasValidSegments(isAbsolute ? StringUtils.substringAfter(path, SLASH) : path)) {
            return false;
        }
        return !isAbsolute || isInPermittedDirectory(path, permittedDirectories);
    }

    private static boolean hasValidCharacters(final String path) {
        return StringUtils.isNotBlank(path)
                && path.length() <= MAX_PATH_LENGTH
                && !CONTROL_CHARACTERS.matcher(path).find()
                && !path.contains("\\");
    }

    private static boolean hasValidSegments(final String relative) {
        for (String segment : StringUtils.splitPreserveAllTokens(relative, '/')) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isInPermittedDirectory(final String path, final Set<String> permittedDirectories) {
        return permittedDirectories.stream()
                .map(PATH_UTIL::getAbsolutePath)
                .anyMatch(directory -> path.startsWith(Strings.CS.appendIfMissing(directory, SLASH)));
    }

    /**
     * Removes control characters from the specified metadata of the agent and limits its length.
     *
     * @param value
     *         the value to sanitize
     *
     * @return the sanitized value
     */
    static String sanitize(final String value) {
        return StringUtils.left(CONTROL_CHARACTERS.matcher(value).replaceAll(""), MAX_METADATA_LENGTH);
    }

    /**
     * Returns the name of the stored file for the specified path: the SHA-256 hash of the path.
     *
     * @param path
     *         the path of the file
     *
     * @return the name of the stored file
     */
    static String getFileName(final String path) {
        return toHex(createDigest().digest(path.getBytes(StandardCharsets.UTF_8))) + EXTENSION;
    }

    static String toHex(final byte[] hash) {
        return HexFormat.of().formatHex(hash);
    }

    static MessageDigest createDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
