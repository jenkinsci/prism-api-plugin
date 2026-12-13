package io.jenkins.plugins.prism;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * The immutable index of a {@link SourceStore}: maps the paths and aliases of the stored files to their
 * {@link SourceFile} entries. The index is persisted as JSON.
 *
 * @author Ullrich Hafner
 */
final class SourceIndex {
    private static final int VERSION = 1;
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .configure(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES, false)
            .enable(SerializationFeature.INDENT_OUTPUT);
    private static final SourceIndex EMPTY_INDEX = new SourceIndex(Map.of());

    static SourceIndex empty() {
        return EMPTY_INDEX;
    }

    /**
     * Parses the specified JSON content.
     *
     * @param json
     *         the JSON content
     *
     * @return the index
     * @throws IllegalArgumentException
     *         if the content is not a valid index
     */
    static SourceIndex fromJson(final String json) {
        try {
            var dto = MAPPER.readValue(json, IndexDto.class);
            var files = new TreeMap<String, SourceFile>();
            for (FileDto entry : orEmpty(dto.files())) {
                if (entry.path() != null && !entry.path().isEmpty()) {
                    var file = new SourceFile(
                            entry.path(),
                            orEmpty(entry.module()),
                            orEmpty(entry.packageName()),
                            entry.size(),
                            orEmpty(entry.hash()),
                            orEmpty(entry.aliases()),
                            orEmpty(entry.consumers()));
                    files.put(file.getPath(), file);
                }
            }
            return new SourceIndex(files);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid index of source files", exception);
        }
    }

    private static String orEmpty(final String value) {
        return value == null ? "" : value;
    }

    private static <T> List<T> orEmpty(final List<T> values) {
        return values == null ? List.of() : values;
    }

    private final Map<String, SourceFile> files;
    private final Map<String, String> aliases;

    private SourceIndex(final Map<String, SourceFile> files) {
        this.files = Collections.unmodifiableMap(new TreeMap<>(files));
        var aliasMap = new HashMap<String, String>();
        for (SourceFile file : files.values()) {
            file.getAliases().forEach(alias -> aliasMap.putIfAbsent(alias, file.getPath()));
        }
        aliases = Map.copyOf(aliasMap);
    }

    /**
     * Finds the file with the specified path or alias.
     *
     * @param fileName
     *         the path or alias of the file
     *
     * @return the file, or {@link Optional#empty()} if there is no such file
     */
    Optional<SourceFile> find(final String fileName) {
        return get(fileName).or(() -> Optional.ofNullable(aliases.get(fileName)).flatMap(this::get));
    }

    Optional<SourceFile> get(final String path) {
        return Optional.ofNullable(files.get(path));
    }

    boolean contains(final String path) {
        return files.containsKey(path);
    }

    Collection<SourceFile> getFiles() {
        return files.values();
    }

    boolean isEmpty() {
        return files.isEmpty();
    }

    /**
     * Returns a new index that additionally contains the specified files. Files that are already part of this index
     * are not replaced (the first file wins), only their aliases and consumers are merged.
     *
     * @param additionalFiles
     *         the files to add
     *
     * @return the new index
     */
    SourceIndex with(final Collection<SourceFile> additionalFiles) {
        var merged = new TreeMap<>(files);
        for (SourceFile file : additionalFiles) {
            merged.merge(
                    file.getPath(),
                    file,
                    (existing, added) -> existing.withAliasesAndConsumers(added.getAliases(), added.getConsumers()));
        }
        return new SourceIndex(merged);
    }

    /**
     * Returns a new index where the specified consumer is removed from all files. Files without any consumers are
     * removed from the index.
     *
     * @param consumer
     *         the consumer to remove
     *
     * @return the new index
     */
    SourceIndex withoutConsumer(final String consumer) {
        var remaining = new TreeMap<String, SourceFile>();
        for (SourceFile file : files.values()) {
            var reduced = file.withoutConsumer(consumer);
            if (!reduced.getConsumers().isEmpty()) {
                remaining.put(reduced.getPath(), reduced);
            }
        }
        return new SourceIndex(remaining);
    }

    String toJson() {
        var entries = files.values().stream()
                .map(file -> new FileDto(
                        file.getPath(),
                        file.getModule(),
                        file.getPackageName(),
                        file.getSize(),
                        file.getContentHash(),
                        List.copyOf(file.getAliases()),
                        List.copyOf(file.getConsumers())))
                .toList();
        try {
            return MAPPER.writeValueAsString(new IndexDto(VERSION, entries));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Can't serialize index of source files", exception);
        }
    }

    /**
     * The JSON representation of the index.
     *
     * @param version
     *         the version of the format
     * @param files
     *         the files
     */
    record IndexDto(int version, List<FileDto> files) {}

    /**
     * The JSON representation of a file.
     *
     * @param path
     *         the path
     * @param module
     *         the module
     * @param packageName
     *         the package
     * @param size
     *         the size in bytes
     * @param hash
     *         the SHA-256 hash of the content
     * @param aliases
     *         the aliases
     * @param consumers
     *         the consumers
     */
    record FileDto(
            String path,
            String module,
            String packageName,
            long size,
            String hash,
            List<String> aliases,
            List<String> consumers) {}
}
