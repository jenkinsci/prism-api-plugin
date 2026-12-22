package io.jenkins.plugins.prism;

import static org.assertj.core.api.Assertions.*;

import hudson.ExtensionList;
import hudson.model.FreeStyleProject;
import hudson.model.Item;
import hudson.model.Job;
import hudson.model.ModelObject;
import hudson.model.Run;
import hudson.model.User;
import hudson.security.ACL;
import hudson.security.ACLContext;
import io.jenkins.plugins.prism.Marker.MarkerBuilder;
import io.jenkins.plugins.util.IntegrationTestWithJenkinsPerTest;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import jenkins.model.Jenkins;
import org.junit.jupiter.api.Test;
import org.jvnet.hudson.test.MockAuthorizationStrategy;

/**
 * Tests the class {@link SourceCodeViewModel} with permission checks.
 *
 * @author Akash Manna
 */
class SourceCodeViewModelPermissionITest extends IntegrationTestWithJenkinsPerTest {
    private static final String TEST_FILE_NAME = "Test.java";
    private static final String TEST_SOURCE_CODE =
            "public class Test {\n    public static void main(String[] args) {\n        System.out.println(\"Hello\");\n    }\n}";

    @Test
    void shouldHandleSourceCodeViewPermissions() {
        getJenkins().jenkins.setSecurityRealm(getJenkins().createDummySecurityRealm());

        MockAuthorizationStrategy authStrategy = new MockAuthorizationStrategy();
        authStrategy.grant(Jenkins.READ).everywhere().toEveryone();
        authStrategy.grant(Item.READ).everywhere().toEveryone();

        getJenkins().jenkins.setAuthorizationStrategy(authStrategy);

        FreeStyleProject project = createFreeStyleProject();
        Run<?, ?> build = buildSuccessfully(project);

        var alice = Objects.requireNonNull(User.getById("alice", true));
        try (ACLContext context = ACL.as2(alice.impersonate2())) {
            assertThat(context).isNotNull();

            // By default, alice has no WORKSPACE permission, but the global Prism configuration allows viewing source
            // code without permission
            var view = createView(build);

            assertThat(view).isInstanceOfSatisfying(SourceCodeViewModel.class, sourceCodeView -> {
                assertThat(sourceCodeView.getDisplayName()).isEqualTo(TEST_FILE_NAME);
                assertThat(sourceCodeView.getSourceCode()).contains("public class Test");
                assertThat(sourceCodeView.getOwner()).isEqualTo(build);
            });

            PrismConfiguration.getInstance().setProtectSourceCodeByPermission(true);

            // Now, alice does not have permission to view source code
            assertThat(createView(build)).isInstanceOf(PermissionDeniedViewModel.class);

            // Grant WORKSPACE permission to Alice, then she should be able to view source code
            authStrategy.grant(Job.WORKSPACE).everywhere().to(alice);

            assertThat(createView(build)).isInstanceOf(SourceCodeViewModel.class);
        }
    }

    @Test
    void shouldNotCallProvidersWithoutPermission() {
        getJenkins().jenkins.setSecurityRealm(getJenkins().createDummySecurityRealm());
        getJenkins()
                .jenkins
                .setAuthorizationStrategy(new MockAuthorizationStrategy()
                        .grant(Jenkins.READ, Item.READ)
                        .everywhere()
                        .toEveryone());
        Run<?, ?> build = buildSuccessfully(createFreeStyleProject());
        var provider = new RecordingProvider();
        ExtensionList.lookup(SourceMarkerProvider.class).add(0, provider);

        var alice = Objects.requireNonNull(User.getById("alice", true));
        try (ACLContext context = ACL.as2(alice.impersonate2())) {
            assertThat(context).isNotNull();

            PrismConfiguration.getInstance().setProtectSourceCodeByPermission(true);
            assertThat(createViewOfProviders(build)).isInstanceOf(PermissionDeniedViewModel.class);
            assertThat(provider.getFiles()).isEmpty();

            PrismConfiguration.getInstance().setProtectSourceCodeByPermission(false);
            assertThat(createViewOfProviders(build))
                    .isInstanceOfSatisfying(
                            SourceCodeViewModel.class,
                            view -> assertThat(view.getSourceCode()).contains("recording-id"));
            assertThat(provider.getFiles()).containsExactly(TEST_FILE_NAME);
        }
    }

    private ModelObject createViewOfProviders(final Run<?, ?> build) {
        var file = new SourceFile(TEST_FILE_NAME, "", "", 1, "hash", List.of(), List.of("test"));
        return new SourceCodeViewModel.Builder(build, TEST_FILE_NAME)
                .withMarkersOfProviders(file)
                .build(TEST_SOURCE_CODE.lines());
    }

    private ModelObject createView(final Run<?, ?> build) {
        Marker marker = new MarkerBuilder().withLineStart(1).build();
        try (StringReader reader = new StringReader(TEST_SOURCE_CODE)) {
            return SourceCodeViewModel.create(build, TEST_FILE_NAME, reader, marker);
        }
    }

    /** Records the files that have been requested. */
    private static class RecordingProvider extends SourceMarkerProvider {
        private final List<String> files = new ArrayList<>();

        @Override
        public String getId() {
            return "recording";
        }

        @Override
        public String getDisplayName() {
            return "Recording";
        }

        @Override
        public SourceMarkers createMarkers(final Run<?, ?> run, final SourceFile file) {
            files.add(file.getPath());
            return new SourceMarkers(
                    List.of(new MarkerBuilder().withId("id").withLineStart(1).build()));
        }

        List<String> getFiles() {
            return files;
        }
    }
}
