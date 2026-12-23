package io.jenkins.plugins.prism;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import hudson.model.Run;
import io.jenkins.plugins.prism.Marker.MarkerBuilder;
import io.jenkins.plugins.util.JenkinsFacade;
import java.util.List;
import java.util.stream.Stream;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;

/**
 * Tests that a source code view shows the markers of all {@link SourceMarkerProvider providers}.
 *
 * @author Ullrich Hafner
 */
class SourceMarkerProviderTest {
    private static final String FILE_NAME = "Hello.java";
    private static final String PROVIDER = "data-marker-provider";
    private static final String MARKER = "prism-marker";
    private static final String ANNOTATION = "prism-line__annotation";
    private static final String WARNINGS = "warnings";
    private static final String COVERAGE = "coverage";

    @Test
    void shouldCombineMarkersOfAllProviders() {
        var warnings = createProvider(WARNINGS, new SourceMarkers(List.of(createMarker("same-id", 1))));
        var coverage = createProvider(
                COVERAGE,
                new SourceMarkers(
                        List.of(createMarker("same-id", 2), createMarker("", 3)),
                        List.of(new LineAnnotation(2, "1/2", "Partially covered"), new LineAnnotation(3, "0"))));
        var empty = createProvider("empty", SourceMarkers.empty());

        var model = createView(
                new SourceCodeViewModel.Builder(mock(Run.class), FILE_NAME, createJenkins(warnings, coverage, empty))
                        .withMarkers(List.of(createMarker("same-id", 1)))
                        .withLineAnnotations(List.of(new LineAnnotation(3, "page")))
                        .withMarkersOfProviders(createFile()));

        assertThat(model.getMarkerProviders()).containsExactly(warnings, coverage);
        var document = Jsoup.parse(model.getSourceCode());
        assertThat(document.getElementsByClass(MARKER))
                .extracting(Element::id, marker -> marker.attr(PROVIDER))
                .containsExactly(
                        tuple("same-id", ""),
                        tuple("warnings-same-id", WARNINGS),
                        tuple("coverage-same-id", COVERAGE),
                        tuple("prism-marker-4", COVERAGE));
        assertThat(document.getElementsByClass(ANNOTATION))
                .extracting(Element::text, annotation -> annotation.attr("tooltip"), a -> a.attr(PROVIDER))
                .containsExactly(tuple("1/2", "Partially covered", COVERAGE), tuple("page", "", ""));
    }

    @Test
    void shouldKeepPropertiesOfProvidedMarkers() {
        var marker = new MarkerBuilder()
                .withId("id")
                .withTitle("Title")
                .withDescription("Description")
                .withLineStart(1)
                .withLineEnd(1)
                .withColumnStart(2)
                .withColumnEnd(3)
                .withAdditionalRange(3, 3)
                .withSeverity(Marker.Severity.ERROR)
                .withBadge("Badge")
                .withLink("Link", "url")
                .withData("state", "new")
                .withData("provider", "will be replaced")
                .withGutter()
                .withNavigation()
                .build();

        assertThat(marker.withProvider(WARNINGS))
                .usingRecursiveComparison()
                .ignoringFields("id", "data")
                .isEqualTo(marker);
        assertThat(marker.withProvider(WARNINGS).getId()).isEqualTo("warnings-id");
        assertThat(marker.withProvider(WARNINGS).getData())
                .containsOnly(entry("state", "new"), entry("provider", WARNINGS));
    }

    @Test
    void shouldShowSourceCodeIfProviderFails() {
        var broken = createProvider("broken", SourceMarkers.empty());
        when(broken.createMarkers(any(), any())).thenThrow(new IllegalStateException("Broken"));
        var warnings = createProvider(WARNINGS, new SourceMarkers(List.of(createMarker("id", 1))));

        var model =
                createView(new SourceCodeViewModel.Builder(mock(Run.class), FILE_NAME, createJenkins(broken, warnings))
                        .withMarkersOfProviders(createFile()));

        assertThat(model.getMarkerProviders()).containsExactly(warnings);
        assertThat(getMarkers(Jsoup.parse(model.getSourceCode()))).containsExactly("warnings-id");
    }

    @Test
    void shouldNotUseProvidersByDefault() {
        var warnings = createProvider(WARNINGS, new SourceMarkers(List.of(createMarker("id", 1))));

        var model = createView(new SourceCodeViewModel.Builder(mock(Run.class), FILE_NAME, createJenkins(warnings))
                .withMarkers(List.of(createMarker("page", 1))));

        assertThat(model.getMarkerProviders()).isEmpty();
        assertThat(getMarkers(Jsoup.parse(model.getSourceCode()))).containsExactly("page");
        verify(warnings, never()).createMarkers(any(), any());
    }

    private List<String> getMarkers(final Document document) {
        return document.getElementsByClass(MARKER).stream().map(Element::id).toList();
    }

    private SourceCodeViewModel createView(final SourceCodeViewModel.Builder builder) {
        var view = builder.withoutPermissionCheck().build(Stream.of("one", "two", "three"));
        assertThat(view).isInstanceOf(SourceCodeViewModel.class);
        return (SourceCodeViewModel) view;
    }

    private Marker createMarker(final String id, final int line) {
        return new MarkerBuilder()
                .withId(id)
                .withTitle("Title")
                .withLineStart(line)
                .build();
    }

    private SourceFile createFile() {
        return new SourceFile("src/" + FILE_NAME, "", "", 1, "hash", List.of(), List.of(WARNINGS));
    }

    private JenkinsFacade createJenkins(final SourceMarkerProvider... providers) {
        var jenkins = mock(JenkinsFacade.class);
        when(jenkins.getExtensionsFor(SourceMarkerProvider.class)).thenReturn(List.of(providers));
        return jenkins;
    }

    private SourceMarkerProvider createProvider(final String id, final SourceMarkers markers) {
        var provider = mock(SourceMarkerProvider.class);
        when(provider.getId()).thenReturn(id);
        when(provider.createMarkers(any(), any())).thenReturn(markers);
        return provider;
    }
}
