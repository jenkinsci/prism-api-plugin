package io.jenkins.plugins.prism;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import edu.hm.hafner.util.FilteredLog;
import edu.hm.hafner.util.PathUtil;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.jenkins.plugins.util.GlobalConfigurationFacade;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Tests the class {@link PrismConfiguration}.
 *
 * @author Ullrich Hafner
 */
@SuppressFBWarnings("DMI_HARDCODED_ABSOLUTE_FILENAME")
class PrismConfigurationTest {
    private static final PathUtil PATH_UTIL = new PathUtil();

    private static final String FIRST = "/One";
    private static final String SECOND = "/Two";
    private static final String ABSOLUTE_NOT_EXISTING = "/Three";
    private static final String RELATIVE = "Relative";

    private static final String NORMALIZED = PATH_UTIL.getAbsolutePath("/workspace");

    private static final List<PermittedSourceCodeDirectory> SOURCE_ROOTS =
            Arrays.asList(new PermittedSourceCodeDirectory(FIRST), new PermittedSourceCodeDirectory(SECOND));
    private static final SourceDirectoryFilter FILTER = new SourceDirectoryFilter();

    @Test
    void shouldHaveNoRootFoldersWhenCreated() {
        PrismConfiguration configuration = createConfiguration();

        assertThat(configuration.getSourceDirectories()).isEmpty();

        FilteredLog log = new FilteredLog("Error");
        assertThat(get(configuration, log, "")).isEmpty();
        assertThat(get(configuration, log, "-")).isEmpty();
        assertThat(get(configuration, log, RELATIVE)).containsExactly(getWorkspaceChild(RELATIVE));
        assertThat(log.getErrorMessages()).isEmpty();
        assertThat(get(configuration, log, ABSOLUTE_NOT_EXISTING)).isEmpty();
        assertThat(log.getErrorMessages())
                .anySatisfy(m -> assertThat(m).contains("Removing").contains("'/Three'"));
    }

    /**
     * Verifies that the maximum size of stored source code files uses a default value and rejects values that are
     * not positive.
     */
    @Test
    void shouldConfigureMaximumSourceFileSize() {
        GlobalConfigurationFacade facade = mock(GlobalConfigurationFacade.class);
        PrismConfiguration configuration = new PrismConfiguration(facade);

        assertThat(configuration.getMaximumSourceFileSize()).isEqualTo(5);
        assertThat(configuration.getMaximumSourceFileSizeInBytes()).isEqualTo(5L * 1024 * 1024);

        configuration.setMaximumSourceFileSize(12);
        assertThat(configuration.getMaximumSourceFileSize()).isEqualTo(12);
        assertThat(configuration.getMaximumSourceFileSizeInBytes()).isEqualTo(12L * 1024 * 1024);
        verify(facade).save();

        configuration.setMaximumSourceFileSize(0);
        assertThat(configuration.getMaximumSourceFileSize()).isEqualTo(5);
        configuration.setMaximumSourceFileSize(-1);
        assertThat(configuration.getMaximumSourceFileSize()).isEqualTo(5);
    }

    @Test
    void shouldSaveConfigurationIfFoldersAreAdded() {
        GlobalConfigurationFacade facade = mock(GlobalConfigurationFacade.class);
        PrismConfiguration configuration = new PrismConfiguration(facade);

        configuration.setSourceDirectories(SOURCE_ROOTS);

        verify(facade).save();
        assertThat(configuration.getSourceDirectories()).isEqualTo(SOURCE_ROOTS);

        FilteredLog log = new FilteredLog("Error");
        assertThat(get(configuration, log, "")).isEmpty();
        assertThat(get(configuration, log, "-")).isEmpty();
        assertThat(get(configuration, log, FIRST)).containsExactly(FIRST);
        assertThat(get(configuration, log, RELATIVE)).containsExactly(getWorkspaceChild(RELATIVE));
        assertThat(get(configuration, log, RELATIVE, FIRST))
                .containsExactlyInAnyOrder(FIRST, getWorkspaceChild(RELATIVE));
        assertThat(log.getErrorMessages()).isEmpty();
        assertThat(get(configuration, log, ABSOLUTE_NOT_EXISTING)).isEmpty();
        assertThat(log.getErrorMessages())
                .anySatisfy(m -> assertThat(m).contains("Removing").contains("'/Three'"));
        assertThat(get(configuration, log, ABSOLUTE_NOT_EXISTING, FIRST)).containsExactly(FIRST);

        configuration.clearRepeatableProperties();
        assertThat(configuration.getSourceDirectories()).isEmpty();
    }

    @Test
    void shouldNormalizePath() {
        PrismConfiguration configuration = createConfiguration();

        configuration.setSourceDirectories(Arrays.asList(
                new PermittedSourceCodeDirectory("/absolute/unix"),
                new PermittedSourceCodeDirectory("C:\\absolute\\windows")));

        String relativeUnix = "relative/unix";
        String relativeWindows = "relative\\windows";
        String absoluteUnix = "/absolute/unix";
        String absoluteWindows = "C:\\absolute\\windows";
        String absoluteWindowsNormalized = "C:/absolute/windows";

        FilteredLog log = new FilteredLog("Error");
        assertThat(get(configuration, log, relativeUnix)).containsExactly(getWorkspaceChild(relativeUnix));
        assertThat(get(configuration, log, relativeWindows)).containsExactly(getWorkspaceChild(relativeWindows));
        assertThat(get(configuration, log, absoluteUnix)).containsExactly(absoluteUnix);
        assertThat(get(configuration, log, absoluteWindows)).containsExactly(normalize(absoluteWindows));
        assertThat(get(configuration, log, absoluteWindowsNormalized)).containsExactly(absoluteWindowsNormalized);
        assertThat(log.getErrorMessages()).isEmpty();
    }

    private String getWorkspaceChild(final String expected) {
        return PATH_UTIL.createAbsolutePath(NORMALIZED, expected);
    }

    private String normalize(final String remote) {
        return PATH_UTIL.getAbsolutePath(remote);
    }

    private List<String> get(
            final PrismConfiguration configuration, final FilteredLog log, final String... absolutePaths) {
        Set<String> sourceDirectories = configuration.getSourceDirectories().stream()
                .map(PermittedSourceCodeDirectory::getPath)
                .map(PATH_UTIL::getAbsolutePath)
                .collect(Collectors.toSet());
        return FILTER.getPermittedSourceDirectories(NORMALIZED, sourceDirectories, asSet(absolutePaths), log).stream()
                .map(this::normalize)
                .collect(Collectors.toList());
    }

    private Set<String> asSet(final String... absolutePaths) {
        return new HashSet<>(Arrays.asList(absolutePaths));
    }

    private PrismConfiguration createConfiguration() {
        return new PrismConfiguration(mock(GlobalConfigurationFacade.class));
    }
}
