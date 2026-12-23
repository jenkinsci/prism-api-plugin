package io.jenkins.plugins.prism;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.apache.commons.lang3.StringUtils;

/**
 * Marks a line, some characters in a line, or a multi-line block in the source code. A marker can optionally be
 * enriched with a message, description, and icon. Additionally, a marker has a severity that defines the color of
 * the marked lines and of the box that shows the details. The box can show a list of badges (short labels like the
 * name of a tool or a category) and a list of links to related pages.
 *
 * <p>
 * A marker can additionally mark some further ranges of the same file, e.g., the related lines of a warning that refers
 * to several locations. The box of the marker is shown after the primary range only, but the lines of all ranges are
 * highlighted, and selecting the marker (or one of its lines) highlights all ranges.
 * </p>
 *
 * @author Ullrich Hafner
 */
@SuppressWarnings("PMD.DataClass")
public class Marker {
    private static final String PROVIDER = "provider";

    private final String id;
    private final String title;
    private final String icon;
    private final String description;

    private final int lineStart;
    private final int lineEnd;
    private final int columnStart;
    private final int columnEnd;

    private final Severity severity;
    private final List<Badge> badges;
    private final List<Link> links;
    private final Map<String, String> data;
    private final boolean navigable;
    private final List<Range> additionalRanges;
    private final boolean gutter;

    @SuppressWarnings("checkstyle:ParameterNumber")
    Marker(
            final String id,
            final String title,
            final String icon,
            final String description,
            final int lineStart,
            final int lineEnd,
            final int columnStart,
            final int columnEnd,
            final Severity severity,
            final List<Badge> badges,
            final List<Link> links,
            final Map<String, String> data,
            final boolean navigable,
            final List<Range> additionalRanges,
            final boolean gutter) {
        this.id = id;
        this.title = title;
        this.icon = icon;
        this.description = description;
        this.lineStart = lineStart;
        this.lineEnd = lineEnd;
        this.columnStart = columnStart;
        this.columnEnd = columnEnd;
        this.severity = severity;
        this.badges = List.copyOf(badges);
        this.links = List.copyOf(links);
        this.data = Map.copyOf(data);
        this.navigable = navigable;
        this.additionalRanges = List.copyOf(additionalRanges);
        this.gutter = gutter;
    }

    /**
     * Returns a copy of this marker that has been created by the specified provider: the ID of the provider is the
     * prefix of the ID of the marker, and it is part of the data of the marker. A marker without an ID still has no ID.
     *
     * @param provider
     *         the ID of the provider
     *
     * @return the copy
     */
    Marker withProvider(final String provider) {
        var providerData = new LinkedHashMap<>(data);
        providerData.put(PROVIDER, provider);
        return new Marker(
                StringUtils.isBlank(id) ? id : provider + "-" + id,
                title,
                icon,
                description,
                lineStart,
                lineEnd,
                columnStart,
                columnEnd,
                severity,
                badges,
                links,
                providerData,
                navigable,
                additionalRanges,
                gutter);
    }

    /**
     * Returns the ID of this marker. The ID is used as ID of the HTML element that shows the marker in the source
     * code view, so it can be used as fragment of a URL to select and scroll to the marker.
     *
     * @return the ID of the marker, or an empty string if no ID has been defined
     */
    public String getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getIcon() {
        return icon;
    }

    public String getDescription() {
        return description;
    }

    public int getLineStart() {
        return lineStart;
    }

    public int getLineEnd() {
        return lineEnd;
    }

    public int getColumnStart() {
        return columnStart;
    }

    public int getColumnEnd() {
        return columnEnd;
    }

    /**
     * Returns the severity of this marker. The severity defines the color of the marked lines and of the box that
     * shows the details of the marker.
     *
     * @return the severity
     */
    public Severity getSeverity() {
        return severity;
    }

    /**
     * Returns the badges of this marker. Badges are short labels that are shown in the header of the box, e.g., the
     * name of a tool, a category, or a state like "new".
     *
     * @return the badges, the list may be empty
     */
    public List<Badge> getBadges() {
        return badges;
    }

    /**
     * Returns the links of this marker. Links are shown in the footer of the box and refer to related pages.
     *
     * @return the links, the list may be empty
     */
    public List<Link> getLinks() {
        return links;
    }

    /**
     * Returns additional data of this marker. Each entry is rendered as an attribute {@code data-marker-<name>} of
     * the box of the marker, so client side scripts can use the data, e.g., to filter the markers.
     *
     * @return the data of the marker, the map may be empty
     */
    public Map<String, String> getData() {
        return data;
    }

    /**
     * Returns whether this marker is part of the navigation between the markers (keys, floating buttons, and
     * overview ruler), even if it has neither a title nor a description. Markers with a title or a description are
     * always part of the navigation.
     *
     * @return {@code true} if the marker has been added to the navigation explicitly, {@code false} otherwise
     * @see MarkerBuilder#withNavigation()
     */
    public boolean isNavigable() {
        return navigable;
    }

    /**
     * Returns the additional ranges of this marker, i.e., the ranges besides the primary range that is defined by
     * {@link #getLineStart()} and {@link #getLineEnd()}. The ranges are sorted by their position in the file.
     *
     * @return the additional ranges, the list may be empty
     * @see MarkerBuilder#withAdditionalRange(int, int)
     */
    public List<Range> getAdditionalRanges() {
        return additionalRanges;
    }

    /**
     * Returns whether the lines of this marker get only a stripe at the edge of the source code view, in the color of
     * the severity. Otherwise, the lines are highlighted with a background.
     *
     * @return {@code true} if the lines get only a stripe, {@code false} if the lines are highlighted
     * @see MarkerBuilder#withGutter()
     */
    public boolean isGutter() {
        return gutter;
    }

    /**
     * A range of lines in the source code file, optionally restricted to some columns of a single line.
     *
     * @param lineStart
     *         the first line (lines start at 1)
     * @param lineEnd
     *         the last line (lines start at 1), not before the first line
     * @param columnStart
     *         the first column (columns start at 1, 0 indicates the whole line)
     * @param columnEnd
     *         the last column (columns start at 1, 0 indicates the whole line), not before the first column
     */
    public record Range(int lineStart, int lineEnd, int columnStart, int columnEnd) {}

    /**
     * The severity of a marker. The severity defines the color of the marked lines and of the box that shows the
     * details of the marker. If several markers with different severities cover the same line, then the line is
     * shown with the highest severity. The severities are ordered from the highest to the lowest severity.
     */
    public enum Severity {
        /** A severe problem, e.g., an error or a line that is not covered by tests. */
        ERROR,
        /** A problem that should be fixed, e.g., a warning or a partially covered line. */
        WARNING,
        /** An information or a minor problem. */
        INFO,
        /** A positive result, e.g., a line that is covered by tests. */
        SUCCESS;

        /**
         * Returns the name of the CSS modifier for this severity.
         *
         * @return the CSS modifier
         */
        String getCssModifier() {
            return name().toLowerCase(Locale.ENGLISH);
        }
    }

    /**
     * A short label that is shown in the header of the box of a marker.
     */
    public static final class Badge {
        private final String text;
        private final String tooltip;
        private final String url;

        /**
         * Creates a new badge.
         *
         * @param text
         *         the text of the badge, must not contain HTML tags
         * @param tooltip
         *         the tooltip of the badge, use an empty string if there is no tooltip
         */
        public Badge(final String text, final String tooltip) {
            this(text, tooltip, StringUtils.EMPTY);
        }

        /**
         * Creates a new badge that is a link.
         *
         * @param text
         *         the text of the badge, must not contain HTML tags
         * @param tooltip
         *         the tooltip of the badge, use an empty string if there is no tooltip
         * @param url
         *         the URL of the badge, use an empty string if the badge is no link
         */
        public Badge(final String text, final String tooltip, final String url) {
            this.text = text;
            this.tooltip = tooltip;
            this.url = url;
        }

        public String getText() {
            return text;
        }

        public String getTooltip() {
            return tooltip;
        }

        public String getUrl() {
            return url;
        }
    }

    /**
     * A link to a related page that is shown in the footer of the box of a marker.
     */
    public static final class Link {
        private final String label;
        private final String url;
        private final String icon;

        /**
         * Creates a new link.
         *
         * @param label
         *         the label of the link, must not contain HTML tags
         * @param url
         *         the URL of the link
         * @param icon
         *         the icon of the link (a symbol or the URL of an image), use an empty string if there is no icon
         */
        public Link(final String label, final String url, final String icon) {
            this.label = label;
            this.url = url;
            this.icon = icon;
        }

        public String getLabel() {
            return label;
        }

        public String getUrl() {
            return url;
        }

        public String getIcon() {
            return icon;
        }
    }

    /**
     * Creates {@link Marker markers} using the builder pattern.
     *
     * @author Ullrich Hafner
     */
    @SuppressWarnings({"ParameterHidesMemberVariable", "checkstyle:HiddenField"})
    public static class MarkerBuilder {
        private static final Pattern DATA_NAME = Pattern.compile("[a-z][a-z0-9-]*");

        private String id = StringUtils.EMPTY;
        private Severity severity = Severity.WARNING;
        private final List<Badge> badges = new ArrayList<>();
        private final List<Link> links = new ArrayList<>();
        private final Map<String, String> data = new LinkedHashMap<>();
        private String title = StringUtils.EMPTY;
        private String icon = StringUtils.EMPTY;
        private String description = StringUtils.EMPTY;
        private int lineStart;
        private int lineEnd;
        private int columnStart;
        private int columnEnd;
        private boolean navigable;
        private final List<Range> additionalRanges = new ArrayList<>();
        private boolean gutter;

        /**
         * Defines the ID of the marker. The ID is used as ID of the HTML element that shows the marker in the source
         * code view, so it must be unique within a source code view. If no ID is defined, then a unique ID is
         * generated when the source code is rendered.
         *
         * @param id
         *         the ID of the marker
         *
         * @return this builder
         */
        public MarkerBuilder withId(final String id) {
            this.id = id;
            return this;
        }

        /**
         * Defines the severity of the marker. If no severity is defined, then {@link Severity#WARNING} is used.
         *
         * @param severity
         *         the severity of the marker
         *
         * @return this builder
         */
        public MarkerBuilder withSeverity(final Severity severity) {
            this.severity = severity;
            return this;
        }

        /**
         * Adds a badge to the marker. The badges are shown in the order they have been added.
         *
         * @param text
         *         the text of the badge, must not contain HTML tags
         *
         * @return this builder
         */
        public MarkerBuilder withBadge(final String text) {
            return withBadge(text, StringUtils.EMPTY);
        }

        /**
         * Adds a badge with a tooltip to the marker. The badges are shown in the order they have been added.
         *
         * @param text
         *         the text of the badge, must not contain HTML tags
         * @param tooltip
         *         the tooltip of the badge
         *
         * @return this builder
         */
        public MarkerBuilder withBadge(final String text, final String tooltip) {
            badges.add(new Badge(text, tooltip));
            return this;
        }

        /**
         * Adds a badge with a tooltip to the marker that is a link, e.g., to the commit of the marked lines. The
         * badges are shown in the order they have been added.
         *
         * @param text
         *         the text of the badge, must not contain HTML tags
         * @param tooltip
         *         the tooltip of the badge
         * @param url
         *         the URL of the badge, use an empty string if the badge is no link
         *
         * @return this builder
         */
        public MarkerBuilder withBadge(final String text, final String tooltip, final String url) {
            badges.add(new Badge(text, tooltip, url));
            return this;
        }

        /**
         * Adds a link to the marker. The links are shown in the order they have been added.
         *
         * @param label
         *         the label of the link, must not contain HTML tags
         * @param url
         *         the URL of the link
         *
         * @return this builder
         */
        public MarkerBuilder withLink(final String label, final String url) {
            return withLink(label, url, StringUtils.EMPTY);
        }

        /**
         * Adds a link with an icon to the marker. The links are shown in the order they have been added.
         *
         * @param label
         *         the label of the link, must not contain HTML tags
         * @param url
         *         the URL of the link
         * @param icon
         *         the icon of the link (a symbol or the URL of an image)
         *
         * @return this builder
         */
        public MarkerBuilder withLink(final String label, final String url, final String icon) {
            links.add(new Link(label, url, icon));
            return this;
        }

        /**
         * Adds additional data to the marker. The data is rendered as an attribute {@code data-marker-<name>} of the
         * box of the marker, so client side scripts can use the data, e.g., to filter the markers.
         *
         * @param name
         *         the name of the data, must consist of lowercase letters, digits, and hyphens and must start with a
         *         letter
         * @param value
         *         the value of the data
         *
         * @return this builder
         * @throws IllegalArgumentException
         *         if the name is not valid
         */
        public MarkerBuilder withData(final String name, final String value) {
            if (!DATA_NAME.matcher(name).matches()) {
                throw new IllegalArgumentException("Invalid name of marker data: " + name);
            }
            data.put(name, value);
            return this;
        }

        /**
         * Adds the marker to the navigation between the markers, even if it has neither a title nor a description.
         * Then the keys {@code j} and {@code k}, the floating buttons, and the overview ruler select the marker as
         * well: the lines of the selected marker are highlighted, and the view scrolls to its first line. Use this
         * option for markers that only highlight lines, e.g., a block of lines that is not covered by tests. Markers
         * with a title or a description are always part of the navigation.
         *
         * @return this builder
         */
        public MarkerBuilder withNavigation() {
            navigable = true;
            return this;
        }

        /**
         * Shows only a stripe at the edge of the marked lines, in the color of the severity. The lines are not
         * highlighted with a background, and the columns of the marker are not marked. Use this option for markers that
         * cover many lines (e.g., the coverage of a file), so that the other markers in these lines remain visible: the
         * highlight of a line does not depend on the severity of its stripe. Such a marker does not prevent that its
         * lines are collapsed, and it is part of the overview ruler only if it is part of the navigation.
         *
         * @return this builder
         */
        public MarkerBuilder withGutter() {
            gutter = true;
            return this;
        }

        /**
         * Adds a further range of lines to the marker, besides the primary range that is defined by
         * {@link #withLineStart(int)} and {@link #withLineEnd(int)}. Use this option for a marker that refers to
         * several locations in the same file, e.g., a warning with some related lines. The box of the marker is
         * shown after the primary range only. The lines of all ranges are highlighted, and the marker is selected by
         * any line of its ranges. Ranges without a line (line 0) and duplicates of other ranges are skipped.
         *
         * @param lineStart
         *         the first line of the range (lines start at 1)
         * @param lineEnd
         *         the last line of the range (lines start at 1)
         *
         * @return this builder
         */
        public MarkerBuilder withAdditionalRange(final int lineStart, final int lineEnd) {
            return withAdditionalRange(lineStart, lineEnd, 0, 0);
        }

        /**
         * Adds a further range to the marker, besides the primary range that is defined by
         * {@link #withLineStart(int)} and {@link #withLineEnd(int)}. If the range is a single line, then the columns
         * mark some characters of the line. See {@link #withAdditionalRange(int, int)} for details.
         *
         * @param lineStart
         *         the first line of the range (lines start at 1)
         * @param lineEnd
         *         the last line of the range (lines start at 1)
         * @param columnStart
         *         the first column of the range (columns start at 1, 0 indicates the whole line)
         * @param columnEnd
         *         the last column of the range (columns start at 1)
         *
         * @return this builder
         */
        public MarkerBuilder withAdditionalRange(
                final int lineStart, final int lineEnd, final int columnStart, final int columnEnd) {
            additionalRanges.add(createRange(lineStart, lineEnd, columnStart, columnEnd));
            return this;
        }

        /**
         * Defines the title of the marker. This title must not contain HTML tags.
         *
         * @param title
         *         the title, should fit into a single line
         *
         * @return this builder
         */
        public MarkerBuilder withTitle(final String title) {
            this.title = title;
            return this;
        }

        /**
         * Defines the icon of the marker.
         *
         * @param icon
         *         the icon (if available use an SVG icon)
         *
         * @return this builder
         */
        public MarkerBuilder withIcon(final String icon) {
            this.icon = icon;
            return this;
        }

        /**
         * Defines the title of the marker.
         *
         * @param description
         *         the detailed description of the maker. This description may contain valid HTML elements.
         *
         * @return this builder
         */
        public MarkerBuilder withDescription(final String description) {
            this.description = description;
            return this;
        }

        /**
         * Defines the first line of this marker (lines start at 1; 0 indicates the whole file).
         *
         * @param lineStart
         *         the first line
         *
         * @return this builder
         */
        public MarkerBuilder withLineStart(final int lineStart) {
            this.lineStart = lineStart;
            return this;
        }

        /**
         * Defines the last line of this marker (lines start at 1).
         *
         * @param lineEnd
         *         the last line
         *
         * @return this builder
         */
        public MarkerBuilder withLineEnd(final int lineEnd) {
            this.lineEnd = lineEnd;
            return this;
        }

        /**
         * Defines the first column of this marker (columns start at 1, 0 indicates the whole line).
         *
         * @param columnStart
         *         the first column
         *
         * @return this builder
         */
        public MarkerBuilder withColumnStart(final int columnStart) {
            this.columnStart = columnStart;
            return this;
        }

        /**
         * Defines the last column of this marker (columns start at 1).
         *
         * @param columnEnd
         *         the last column
         *
         * @return this builder
         */
        public MarkerBuilder withColumnEnd(final int columnEnd) {
            this.columnEnd = columnEnd;
            return this;
        }

        /**
         * Creates an immutable {@link Marker} instance using the configured properties.
         *
         * @return the new annotation
         */
        public Marker build() {
            var primary = createRange(lineStart, lineEnd, columnStart, columnEnd);
            var ranges = additionalRanges.stream()
                    .filter(range -> range.lineStart() >= 1)
                    .filter(range -> !range.equals(primary))
                    .distinct()
                    .sorted(Comparator.comparingInt(Range::lineStart)
                            .thenComparingInt(Range::lineEnd)
                            .thenComparingInt(Range::columnStart))
                    .toList();

            return new Marker(
                    id,
                    title,
                    icon,
                    description,
                    primary.lineStart(),
                    primary.lineEnd(),
                    primary.columnStart(),
                    primary.columnEnd(),
                    severity,
                    badges,
                    links,
                    data,
                    navigable,
                    ranges,
                    gutter);
        }

        private Range createRange(
                final int providedLineStart,
                final int providedLineEnd,
                final int providedColumnStart,
                final int providedColumnEnd) {
            int start = defaultInteger(providedLineStart);
            int end = defaultInteger(providedLineEnd) == 0 ? start : defaultInteger(providedLineEnd);
            int columnFrom = defaultInteger(providedColumnStart);
            int columnTo = defaultInteger(providedColumnEnd) == 0 ? columnFrom : defaultInteger(providedColumnEnd);
            return new Range(
                    start == 0 ? end : Math.min(start, end),
                    Math.max(start, end),
                    columnFrom == 0 ? columnTo : Math.min(columnFrom, columnTo),
                    Math.max(columnFrom, columnTo));
        }

        /**
         * Creates a default Integer representation for undefined input parameters.
         *
         * @param integer
         *         the integer to check
         *
         * @return the valid string or a default string if the specified string is not valid
         */
        private int defaultInteger(final int integer) {
            return Math.max(integer, 0);
        }
    }
}
