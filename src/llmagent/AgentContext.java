package llmagent;

import java.awt.Component;
import java.awt.Container;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;

import javax.swing.text.JTextComponent;

import oracle.ide.Context;
import oracle.ide.Ide;
import oracle.ide.editor.Editor;
import oracle.ide.editor.EditorManager;
import oracle.ide.model.Node;
import oracle.ide.model.Project;
import oracle.ide.model.Workspace;
import oracle.ide.net.URLFileSystem;
import oracle.jdeveloper.compiler.BuildSystemConfiguration;

/** Snapshot of the active JDeveloper project and, optionally, editor contents. */
final class AgentContext {
    private final Path root;
    private final Project project;
    private final Path activeFile;
    private final String activeContent;
    private final Charset charset;
    private final int selectionStart;
    private final int selectionEnd;
    private final String selectedText;

    private AgentContext(Path root, Project project, Path activeFile, String activeContent, Charset charset,
                         int selectionStart, int selectionEnd, String selectedText) {
        this.root = root;
        this.project = project;
        this.activeFile = activeFile;
        this.activeContent = activeContent;
        this.charset = charset;
        this.selectionStart = selectionStart;
        this.selectionEnd = selectionEnd;
        this.selectedText = selectedText;
    }

    static AgentContext capture() {
        return capture(null);
    }

    static AgentContext capture(Context invocationContext) {
        Editor editor = editorFromContext(invocationContext);
        Context editorContext = editor == null ? null : editor.getContext();
        Node document = editorContext == null ? null : editorContext.getNode();
        if (document == null && invocationContext != null) {
            document = invocationContext.getNode();
        }
        Path editorFile = nodePath(document);

        Project project = editorContext != null && editorContext.getProject() != null
                ? editorContext.getProject()
                : invocationContext != null && invocationContext.getProject() != null
                        ? invocationContext.getProject() : Ide.getActiveProject();
        Path root = nodeRoot(project == null ? null : project.getURL());
        if (root == null) {
            Workspace workspace = editorContext != null && editorContext.getWorkspace() != null
                    ? editorContext.getWorkspace()
                    : invocationContext != null && invocationContext.getWorkspace() != null
                            ? invocationContext.getWorkspace() : Ide.getActiveWorkspace();
            root = nodeRoot(workspace == null ? null : workspace.getURL());
        }
        if (root == null && editorFile != null) {
            root = editorFile.getParent();
        }

        Charset charset = projectCharset(project);
        JTextComponent editorComponent = editorTextComponent(editor);
        String content = null;
        if (editor != null && document != null && editorFile != null) {
            try {
                content = editorText(editorComponent);
                if (content == null) {
                    content = readNode(document, charset);
                }
            } catch (IOException ignored) {
                // The project tools can still read the saved file from disk.
            }
        }
        int selectionStart = -1;
        int selectionEnd = -1;
        String selectedText = "";
        if (editorComponent != null && editorComponent.getSelectionStart() < editorComponent.getSelectionEnd()) {
            selectionStart = editorComponent.getSelectionStart();
            selectionEnd = editorComponent.getSelectionEnd();
            selectedText = editorComponent.getSelectedText();
            if (selectedText == null) {
                selectedText = "";
                selectionStart = -1;
                selectionEnd = -1;
            }
        }
        return new AgentContext(root, project, editorFile, content, charset,
                selectionStart, selectionEnd, selectedText);
    }

    static boolean hasSelection(Context invocationContext) {
        JTextComponent component = editorTextComponent(editorFromContext(invocationContext));
        return component != null && component.getSelectionStart() < component.getSelectionEnd();
    }

    AgentContext withoutEditorFile() {
        return new AgentContext(root, project, null, null, charset, -1, -1, "");
    }

    Path getRoot() {
        return root;
    }

    Project getProject() {
        return project;
    }

    Path getActiveFile() {
        return activeFile;
    }

    String getActiveContent() {
        return activeContent;
    }

    Charset getCharset() {
        return charset;
    }

    int getSelectionStart() {
        return selectionStart;
    }

    int getSelectionEnd() {
        return selectionEnd;
    }

    String getSelectedText() {
        return selectedText;
    }

    boolean hasSelection() {
        return selectionStart >= 0 && selectionEnd > selectionStart && !selectedText.isEmpty();
    }

    static Node activeNode() {
        Editor editor = activeEditor();
        return editor == null || editor.getContext() == null ? null : editor.getContext().getNode();
    }

    static Path nodePath(Node node) {
        if (node == null || node.getURL() == null || !"file".equalsIgnoreCase(node.getURL().getProtocol())) {
            return null;
        }
        try {
            return new File(URLFileSystem.getPlatformPathName(node.getURL())).getCanonicalFile().toPath();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static Editor activeEditor() {
        try {
            Editor editor = EditorManager.getEditorManager().getCurrentEditor();
            if (editor != null) {
                return editor;
            }
        } catch (RuntimeException ignored) {
            // Fall through to the last IDE view, which may remain useful while the agent pane has focus.
        }
        try {
            if (Ide.getMainWindow().getLastActiveView() instanceof Editor) {
                return (Editor) Ide.getMainWindow().getLastActiveView();
            }
        } catch (RuntimeException ignored) {
            // JDeveloper may not have an active editor during startup.
        }
        return null;
    }

    private static Editor editorFromContext(Context context) {
        if (context != null && context.getView() instanceof Editor) {
            return (Editor) context.getView();
        }
        return activeEditor();
    }

    private static Path nodeRoot(URL url) {
        if (url == null || !"file".equalsIgnoreCase(url.getProtocol())) {
            return null;
        }
        try {
            File node = new File(URLFileSystem.getPlatformPathName(url)).getCanonicalFile();
            File directory = node.isDirectory() ? node : node.getParentFile();
            return directory == null ? null : directory.toPath();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static Charset projectCharset(Project project) {
        if (project != null) {
            try {
                String name = BuildSystemConfiguration.getInstance(project).getCurrentEncoding();
                if (name != null && !name.trim().isEmpty()) {
                    return Charset.forName(name.trim());
                }
            } catch (RuntimeException ignored) {
                // The JDeveloper default is the fallback for projects without compiler settings.
            }
        }
        return Charset.defaultCharset() == null ? StandardCharsets.UTF_8 : Charset.defaultCharset();
    }

    private static String readNode(Node node, Charset charset) throws IOException {
        try (InputStream stream = node.getInputStream();
             InputStreamReader reader = new InputStreamReader(stream, charset);
             BufferedReader input = new BufferedReader(reader)) {
            StringBuilder result = new StringBuilder();
            char[] buffer = new char[4096];
            int count;
            while ((count = input.read(buffer)) != -1) {
                result.append(buffer, 0, count);
                if (result.length() > AgentTools.MAX_FILE_CHARS) {
                    throw new IOException("active editor content exceeds the context size limit");
                }
            }
            return result.toString();
        }
    }

    private static JTextComponent editorTextComponent(Editor editor) {
        if (editor == null) {
            return null;
        }
        Component gui = editor.getGUI();
        if (!(gui instanceof Container)) {
            return null;
        }
        Deque<Component> queue = new ArrayDeque<Component>();
        queue.add(gui);
        JTextComponent best = null;
        int bestLength = 0;
        while (!queue.isEmpty()) {
            Component current = queue.removeFirst();
            if (current instanceof JTextComponent) {
                int length = ((JTextComponent) current).getDocument().getLength();
                if (length > bestLength) {
                    best = (JTextComponent) current;
                    bestLength = length;
                }
            }
            if (current instanceof Container) {
                for (Component child : ((Container) current).getComponents()) {
                    queue.addLast(child);
                }
            }
        }
        return best;
    }

    private static String editorText(JTextComponent editorComponent) throws IOException {
        if (editorComponent == null || editorComponent.getDocument().getLength() == 0) {
            return null;
        }
        String text = editorComponent.getText();
        if (text.length() > AgentTools.MAX_FILE_CHARS) {
            throw new IOException("active editor content exceeds the context size limit");
        }
        return text;
    }
}
