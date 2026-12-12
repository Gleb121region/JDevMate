package llmagent;

import java.net.URL;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.function.Supplier;

import oracle.ide.model.Project;

final class PendingEdit {
    private final boolean createFile;
    private final Path root;
    private final Path file;
    private final Charset charset;
    private final String oldText;
    private final String newText;
    private final int startOffset;
    private final int endOffset;
    private final String baseline;
    private final String libraryId;
    private final String libraryName;
    private final String libraryOrigin;
    private final Supplier<String> libraryDetails;
    private final Project project;
    private final String technologyKey;

    PendingEdit(boolean createFile, Path root, Path file, Charset charset, String oldText, String newText,
                int startOffset, int endOffset, String baseline) {
        this.createFile = createFile;
        this.root = root;
        this.file = file;
        this.charset = charset;
        this.oldText = oldText;
        this.newText = newText;
        this.startOffset = startOffset;
        this.endOffset = endOffset;
        this.baseline = baseline;
        this.libraryId = null;
        this.libraryName = null;
        this.libraryOrigin = null;
        this.libraryDetails = null;
        this.project = null;
        this.technologyKey = null;
    }

    private PendingEdit(Path root, Project project, String libraryId, String libraryName,
                        String libraryOrigin, Supplier<String> libraryDetails) {
        this.createFile = false;
        this.root = root;
        this.file = null;
        this.charset = Charset.defaultCharset();
        this.oldText = "";
        this.newText = "";
        this.startOffset = -1;
        this.endOffset = -1;
        this.baseline = null;
        this.libraryId = libraryId;
        this.libraryName = libraryName;
        this.libraryOrigin = libraryOrigin;
        this.libraryDetails = libraryDetails;
        this.project = project;
        this.technologyKey = null;
    }

    private PendingEdit(Path root, Project project, Path file, Charset charset,
                        boolean createDescriptor, String descriptorContent, String technologyKey) {
        this.createFile = createDescriptor;
        this.root = root;
        this.file = file;
        this.charset = charset;
        this.oldText = "";
        this.newText = descriptorContent == null ? "" : descriptorContent;
        this.startOffset = -1;
        this.endOffset = -1;
        this.baseline = null;
        this.libraryId = null;
        this.libraryName = null;
        this.libraryOrigin = null;
        this.libraryDetails = null;
        this.project = project;
        this.technologyKey = technologyKey;
    }

    static PendingEdit addLibrary(Path root, Project project, String libraryId, String libraryName,
                                  String libraryOrigin, String reason, String description, URL[] entries) {
        String purpose = reason == null ? "" : reason.trim();
        String shortReason = purpose.substring(0, Math.min(500, purpose.length()));
        String summary = description.trim();
        int count = entries == null ? -1 : entries.length;
        StringBuilder files = new StringBuilder();
        for (int i = 0; i < count && i < 10; i++) {
            String path = entries[i].getPath();
            files.append("\n  - ").append(path.substring(path.lastIndexOf('/') + 1));
        }
        String preview = files.toString();
        // Resolve labels on display so a pending proposal follows language changes.
        return new PendingEdit(root, project, libraryId, libraryName, libraryOrigin, () -> {
            StringBuilder result = new StringBuilder();
            if (!shortReason.isEmpty()) {
                result.append(Messages.PURPOSE.text()).append(shortReason).append("\n\n");
            }
            result.append(Messages.LIBRARY.text()).append(libraryName)
                    .append(Messages.DEFINITION.text()).append(libraryOrigin)
                    .append("\nID: ").append(libraryId);
            if (!summary.isEmpty()) {
                result.append(Messages.DESCRIPTION.text()).append(summary);
            }
            if (count >= 0) {
                result.append(Messages.ENTRIES.text()).append(count).append(preview);
                if (count > 10) {
                    result.append(Messages.TRUNCATED.text());
                }
            }
            return result.toString();
        });
    }

    static PendingEdit configureJaxwsSupport(Path root, Project project, Path webDescriptor,
                                              Charset charset, boolean createDescriptor,
                                              String descriptorContent) {
        return new PendingEdit(root, project, webDescriptor, charset, createDescriptor,
                descriptorContent, "WebServices");
    }

    boolean isCreateFile() {
        return createFile;
    }

    boolean isAddLibrary() {
        return libraryId != null;
    }

    boolean isJaxwsSupport() {
        return technologyKey != null;
    }

    String getTechnologyKey() {
        return technologyKey;
    }

    String getLibraryId() {
        return libraryId;
    }

    String getLibraryName() {
        return libraryName;
    }

    String getLibraryOrigin() {
        return libraryOrigin;
    }

    String getLibraryDetails() {
        return libraryDetails == null ? null : libraryDetails.get();
    }

    Project getProject() {
        return project;
    }

    Path getRoot() {
        return root;
    }

    Path getFile() {
        return file;
    }

    Charset getCharset() {
        return charset;
    }

    String getOldText() {
        return oldText;
    }

    String getNewText() {
        return newText;
    }

    int getStartOffset() {
        return startOffset;
    }

    int getEndOffset() {
        return endOffset;
    }

    String getBaseline() {
        return baseline;
    }
}
