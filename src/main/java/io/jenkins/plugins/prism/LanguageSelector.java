package io.jenkins.plugins.prism;

import java.util.List;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;

/**
 * Selects the Prism language of a source code file, based on the extension of the file and its content.
 *
 * @author Ullrich Hafner
 */
class LanguageSelector {
    private static final String QT_LINGUIST_PATTERN = "<!DOCTYPE TS>";

    /**
     * Selects the Prism language of the specified file.
     *
     * @param fileName
     *         the name of the file
     * @param lines
     *         the lines of the file
     *
     * @return the CSS class of the language, or an empty string for plain text files that should not be colorized
     */
    @SuppressWarnings({"javancss", "PMD.CyclomaticComplexity"})
    String selectLanguageClass(final String fileName, final List<String> lines) {
        String extension = StringUtils.substringAfterLast(fileName, ".");

        if ("ts".equals(extension) && lines.stream().anyMatch(line -> Strings.CS.contains(line, QT_LINGUIST_PATTERN))) {
            return "language-markup";
        }

        return switch (extension) {
            case "htm", "html", "xml", "xsd" -> "language-markup";
            case "css" -> "language-css";
            case "js" -> "language-javascript";
            case "c" -> "language-c";
            case "cs" -> "language-csharp";
            case "cpp" -> "language-cpp";
            case "Dockerfile" -> "language-docker";
            case "go" -> "language-go";
            case "groovy" -> "language-groovy";
            case "json" -> "language-json";
            case "md" -> "language-markdown";
            case "erb", "jsp", "tag" -> "language-erb";
            case "jav", "java" -> "language-java";
            case "rb" -> "language-ruby";
            case "kt" -> "language-kotlin";
            case "vb" -> "language-vbnet";
            case "pl" -> "language-perl";
            case "php" -> "language-php";
            case "py" -> "language-python";
            case "sql" -> "language-sql";
            case "scala", "sc" -> "language-scala";
            case "swift" -> "language-swift";
            case "ts" -> "language-typescript";
            case "yaml" -> "language-yaml";
            case "log", "txt" -> ""; // Plain text, no syntax highlighting
            default -> "language-clike"; // Best effort for unknown extensions
        };
    }
}
