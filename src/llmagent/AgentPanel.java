package llmagent;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Component;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextPane;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import javax.swing.KeyStroke;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.Style;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

final class AgentPanel extends JPanel {
    private static final long serialVersionUID = 1L;
    private static AgentPanel instance;

    static synchronized AgentPanel getInstance() {
        if (instance == null) {
            instance = new AgentPanel();
        }
        return instance;
    }

    private final List<Runnable> languageUpdates = new ArrayList<Runnable>();
    private final JTextPane transcript = new JTextPane();
    private final JTextArea input = new JTextArea(3, 60);
    private final JTextArea diff = new JTextArea();
    private final JLabel scopeLabel = new JLabel(Messages.OPEN_PROJECT.text());
    private final JLabel modelLabel = new JLabel();
    private final JLabel contextLabel = new JLabel(Messages.NO_CONTEXT.text());
    private final JLabel statusLabel = new JLabel(Messages.CONNECT.text());
    private final JButton settingsButton = button(Messages.SETTINGS);
    private final JButton contextButton = button(Messages.CONTEXT);
    private final JButton reviewButton = button(Messages.REVIEW);
    private final JButton clearButton = button(Messages.NEW_CHAT);
    private final JButton sendButton = button(Messages.SEND);
    private final JButton applyButton = button(Messages.APPLY);
    private final JButton rejectButton = button(Messages.REJECT);
    private final JTabbedPane workspaceTabs = new JTabbedPane();
    private final JPanel conversationView = new JPanel(new BorderLayout(0, 6));
    private final JPanel changesView = new JPanel(new BorderLayout(8, 8));
    private final JPanel changesNotice = new JPanel(new BorderLayout(8, 0));
    private final JLabel changesNoticeLabel = new JLabel();
    private final DefaultListModel<PendingEdit> pendingModel = new DefaultListModel<PendingEdit>();
    private final JList<PendingEdit> changesList = new JList<PendingEdit>(pendingModel);
    private final JLabel proposalTitle = new JLabel(Messages.PROPOSAL.text());

    private AgentConfig config = AgentConfig.load();
    private final List<Map<String, Object>> history = new ArrayList<Map<String, Object>>();
    private final Map<String, Style> speakerStyles = new LinkedHashMap<String, Style>();
    private final List<PendingEdit> pending = new ArrayList<PendingEdit>();
    private Path conversationRoot;
    private AgentContext attachedContext;
    private AgentContext selectionContext;
    private boolean running;
    private boolean reviewOnlyNext;

    private AgentPanel() {
        super(new BorderLayout(8, 8));
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        buildUi();
    }

    private void onLanguageChange(Runnable update) {
        languageUpdates.add(update);
        update.run();
    }

    private JButton button(Messages label) {
        JButton button = new JButton();
        onLanguageChange(() -> button.setText(label.text()));
        return button;
    }

    private JMenuItem menuItem(Messages label) {
        JMenuItem item = new JMenuItem();
        onLanguageChange(() -> item.setText(label.text()));
        return item;
    }

    private void refreshLanguage() {
        for (Runnable update : languageUpdates) {
            update.run();
        }
        LLMAgentController.refreshLanguage();
        updateProjectLabel(conversationRoot != null ? conversationRoot : AgentContext.capture().getRoot());
        if (selectionContext != null) {
            setContextLabel(Messages.SELECTION.format(
                    relativePath(selectionContext.getRoot(), selectionContext.getActiveFile()),
                    lineCount(selectionContext.getSelectedText())));
        } else if (attachedContext != null) {
            setContextLabel(Messages.FILE.text() + relativePath(attachedContext.getRoot(), attachedContext.getActiveFile()));
        } else {
            setContextLabel(Messages.AUTO_CONTEXT.text());
        }
        if (!history.isEmpty() && conversationRoot != null) {
            history.set(0, systemMessage(conversationRoot));
        }
        workspaceTabs.setTitleAt(0, Messages.CHAT.text());
        showPendingProposal();
        revalidate();
        repaint();
    }

    private void buildUi() {
        JPanel top = new JPanel(new BorderLayout(6, 6));
        top.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
        JPanel projectRow = new JPanel(new BorderLayout(8, 0));
        scopeLabel.setFont(scopeLabel.getFont().deriveFont(Font.BOLD));
        scopeLabel.setToolTipText(Messages.SCOPE_HINT.text());
        modelLabel.setForeground(new Color(90, 102, 117));
        modelLabel.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 2));
        projectRow.add(scopeLabel, BorderLayout.CENTER);
        projectRow.add(modelLabel, BorderLayout.EAST);
        top.add(projectRow, BorderLayout.NORTH);

        JPanel actionRow = new JPanel(new BorderLayout(8, 0));
        JPanel primaryActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
        onLanguageChange(() -> contextButton.setToolTipText(Messages.ATTACH_HINT.text()));
        onLanguageChange(() -> reviewButton.setToolTipText(Messages.REVIEW_HINT.text()));
        primaryActions.add(contextButton);
        primaryActions.add(reviewButton);
        actionRow.add(primaryActions, BorderLayout.WEST);

        JPanel secondaryActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        secondaryActions.add(clearButton);
        secondaryActions.add(settingsButton);
        actionRow.add(secondaryActions, BorderLayout.EAST);
        top.add(actionRow, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);

        JPopupMenu contextMenu = new JPopupMenu();
        JMenuItem attachItem = menuItem(Messages.ATTACH);
        JMenuItem selectionItem = menuItem(Messages.CAPTURE);
        JMenuItem clearContextItem = menuItem(Messages.CLEAR_CONTEXT);
        attachItem.addActionListener(event -> attachActiveFile());
        selectionItem.addActionListener(event -> captureSelection());
        clearContextItem.addActionListener(event -> clearContext());
        contextMenu.add(attachItem);
        contextMenu.add(selectionItem);
        contextMenu.addSeparator();
        contextMenu.add(clearContextItem);
        contextButton.addActionListener(event -> contextMenu.show(
                contextButton, 0, contextButton.getHeight()));

        transcript.setEditable(false);
        transcript.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
        transcript.setForeground(new Color(38, 48, 61));
        transcript.setBackground(new Color(250, 251, 253));
        transcript.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        JScrollPane transcriptScroll = new JScrollPane(transcript);
        transcriptScroll.setBorder(BorderFactory.createLineBorder(new Color(218, 224, 232)));
        transcriptScroll.getViewport().setBackground(transcript.getBackground());
        diff.setEditable(false);
        diff.setLineWrap(false);
        diff.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        diff.setTabSize(4);
        diff.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        changesNotice.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 1, 0, new Color(218, 224, 232)),
                BorderFactory.createEmptyBorder(7, 9, 7, 4)));
        changesNotice.add(changesNoticeLabel, BorderLayout.CENTER);
        JButton reviewChangesButton = button(Messages.INSPECT);
        reviewChangesButton.addActionListener(event -> workspaceTabs.setSelectedIndex(1));
        changesNotice.add(reviewChangesButton, BorderLayout.EAST);
        changesNotice.setVisible(false);

        JPanel composer = new JPanel(new BorderLayout(6, 5));
        contextLabel.setForeground(new Color(83, 98, 116));
        contextLabel.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
        composer.add(contextLabel, BorderLayout.NORTH);
        input.setLineWrap(true);
        input.setWrapStyleWord(true);
        input.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
        input.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(195, 205, 217)),
                BorderFactory.createEmptyBorder(7, 8, 7, 8)));
        JScrollPane inputScroll = new JScrollPane(input);
        inputScroll.setBorder(BorderFactory.createEmptyBorder());
        inputScroll.setPreferredSize(new Dimension(600, 92));
        composer.add(inputScroll, BorderLayout.CENTER);
        JPanel sendPanel = new JPanel(new BorderLayout(2, 4));
        sendPanel.add(sendButton, BorderLayout.SOUTH);
        JLabel keyboardHint = new JLabel("Ctrl+Enter");
        keyboardHint.setForeground(new Color(116, 126, 138));
        keyboardHint.setHorizontalAlignment(JLabel.CENTER);
        sendPanel.add(keyboardHint, BorderLayout.NORTH);
        keyboardHint.setText("Ctrl/Cmd+Enter");
        composer.add(sendPanel, BorderLayout.EAST);

        JPanel chatFooter = new JPanel(new BorderLayout(0, 5));
        chatFooter.add(changesNotice, BorderLayout.NORTH);
        chatFooter.add(composer, BorderLayout.SOUTH);
        conversationView.add(transcriptScroll, BorderLayout.CENTER);
        conversationView.add(chatFooter, BorderLayout.SOUTH);
        workspaceTabs.addTab(Messages.CHAT.text(), conversationView);
        workspaceTabs.addTab(Messages.CHANGES.text(), changesView);
        workspaceTabs.setEnabledAt(1, false);
        add(workspaceTabs, BorderLayout.CENTER);
        buildChangesView();

        statusLabel.setBorder(BorderFactory.createEmptyBorder(7, 3, 0, 3));
        statusLabel.setForeground(new Color(85, 96, 109));
        statusLabel.setToolTipText(statusLabel.getText());
        statusLabel.addPropertyChangeListener("text", event ->
                statusLabel.setToolTipText(String.valueOf(event.getNewValue())));
        add(statusLabel, BorderLayout.SOUTH);
        updateModelLabel();
        AgentContext activeContext = AgentContext.capture();
        if (activeContext.getRoot() != null) {
            updateProjectLabel(activeContext.getRoot());
            setContextLabel(Messages.AUTO_CONTEXT.text());
        }

        sendButton.addActionListener(event -> send());
        settingsButton.addActionListener(event -> configure());
        reviewButton.addActionListener(event -> startCodeReview());
        clearButton.addActionListener(event -> clearChat());
        rejectButton.addActionListener(event -> discardCurrentProposal());
        applyButton.addActionListener(event -> applyCurrentProposal());
        input.getInputMap(JComponent.WHEN_FOCUSED).put(
                KeyStroke.getKeyStroke("control ENTER"), "send-message");
        input.getInputMap(JComponent.WHEN_FOCUSED).put(
                KeyStroke.getKeyStroke("meta ENTER"), "send-message");
        input.getActionMap().put("send-message", new AbstractAction() {
            private static final long serialVersionUID = 1L;
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                send();
            }
        });
    }

    private void buildChangesView() {
        changesList.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        changesList.setCellRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean focused) {
                JLabel label = (JLabel) super.getListCellRendererComponent(
                        list, value, index, selected, focused);
                if (value instanceof PendingEdit) {
                    PendingEdit edit = (PendingEdit) value;
                    label.setText(proposalSummary(edit));
                    label.setToolTipText(proposalDescription(edit));
                }
                label.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
                return label;
            }
        });
        changesList.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                showSelectedProposal();
            }
        });

        JScrollPane listScroll = new JScrollPane(changesList);
        listScroll.setPreferredSize(new Dimension(230, 340));
        onLanguageChange(() -> listScroll.setBorder(BorderFactory.createTitledBorder(Messages.QUEUE.text())));
        proposalTitle.setFont(proposalTitle.getFont().deriveFont(Font.BOLD));
        JPanel details = new JPanel(new BorderLayout(6, 6));
        details.setBorder(BorderFactory.createEmptyBorder(4, 2, 2, 2));
        details.add(proposalTitle, BorderLayout.NORTH);
        JScrollPane diffScroll = new JScrollPane(diff);
        diffScroll.setBorder(BorderFactory.createLineBorder(new Color(218, 224, 232)));
        details.add(diffScroll, BorderLayout.CENTER);
        JPanel proposalButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        proposalButtons.add(rejectButton);
        proposalButtons.add(applyButton);
        details.add(proposalButtons, BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, listScroll, details);
        split.setResizeWeight(0.27);
        split.setDividerLocation(230);
        split.setContinuousLayout(true);
        split.setBorder(BorderFactory.createEmptyBorder());
        changesView.add(split, BorderLayout.CENTER);
        proposalTitle.setText(Messages.SELECT_CHANGE.text());
        diff.setText(Messages.EMPTY_CHANGES.text());
        applyButton.setEnabled(false);
        rejectButton.setEnabled(false);
    }

    private void attachActiveFile() {
        if (running) {
            return;
        }
        AgentContext snapshot = AgentContext.capture();
        if (snapshot.getRoot() == null) {
            statusLabel.setText(Messages.NO_PROJECT.text());
            return;
        }
        if (snapshot.getActiveFile() == null || snapshot.getActiveContent() == null) {
            statusLabel.setText(Messages.NO_EDITOR.text());
            return;
        }
        if (!snapshot.getActiveFile().startsWith(snapshot.getRoot())) {
            statusLabel.setText(Messages.OUTSIDE_PROJECT.text());
            return;
        }
        resetForRoot(snapshot.getRoot());
        attachedContext = snapshot;
        selectionContext = null;
        updateProjectLabel(snapshot.getRoot());
        setContextLabel(Messages.FILE.text() + relativePath(snapshot.getRoot(), snapshot.getActiveFile()));
        statusLabel.setText(Messages.ATTACHED.text());
    }

    private void clearContext() {
        attachedContext = null;
        selectionContext = null;
        setContextLabel(Messages.NO_CONTEXT.text());
        statusLabel.setText(Messages.CLEARED.text());
    }

    private void captureSelection() {
        captureSelection(AgentContext.capture());
    }

    boolean captureSelection(AgentContext snapshot) {
        if (running) {
            statusLabel.setText(Messages.RUNNING.text());
            return false;
        }
        if (snapshot.getRoot() == null) {
            statusLabel.setText(Messages.NO_PROJECT.text());
            return false;
        }
        if (!snapshot.hasSelection() || snapshot.getActiveFile() == null) {
            statusLabel.setText(Messages.NO_SELECTION.text());
            return false;
        }
        if (!snapshot.getActiveFile().startsWith(snapshot.getRoot())) {
            statusLabel.setText(Messages.OUTSIDE_SELECTION.text());
            return false;
        }
        resetForRoot(snapshot.getRoot());
        attachedContext = null;
        selectionContext = snapshot;
        String relative = relativePath(snapshot.getRoot(), snapshot.getActiveFile());
        updateProjectLabel(snapshot.getRoot());
        setContextLabel(Messages.SELECTION.format(relative, lineCount(snapshot.getSelectedText())));
        statusLabel.setText(Messages.CAPTURED.format(snapshot.getSelectedText().length()));
        input.requestFocusInWindow();
        return true;
    }

    private void startCodeReview() {
        if (running) {
            return;
        }
        AgentContext snapshot = AgentContext.capture();
        if (snapshot.getRoot() == null || snapshot.getActiveFile() == null
                || snapshot.getActiveContent() == null) {
            statusLabel.setText(Messages.REVIEW_FILE.text());
            return;
        }
        if (!snapshot.getActiveFile().startsWith(snapshot.getRoot())) {
            statusLabel.setText(Messages.OUTSIDE_PROJECT.text());
            return;
        }
        resetForRoot(snapshot.getRoot());
        attachedContext = snapshot;
        selectionContext = null;
        updateProjectLabel(snapshot.getRoot());
        setContextLabel(Messages.REVIEW_PREFIX.text() + relativePath(snapshot.getRoot(), snapshot.getActiveFile()));
        input.setText(Messages.codeReviewPrompt());
        reviewOnlyNext = true;
        send();
    }

    void focusPrompt() {
        workspaceTabs.setSelectedIndex(0);
        input.requestFocusInWindow();
    }

    private void setRunning(boolean busy) {
        running = busy;
        sendButton.setEnabled(!busy);
        settingsButton.setEnabled(!busy);
        contextButton.setEnabled(!busy);
        reviewButton.setEnabled(!busy);
        clearButton.setEnabled(!busy);
    }

    private void send() {
        if (running) {
            return;
        }
        String prompt = input.getText().trim();
        if (prompt.isEmpty()) {
            return;
        }
        AgentContext current = AgentContext.capture();
        Path root = current.getRoot();
        if (root == null && attachedContext != null) {
            root = attachedContext.getRoot();
        }
        if (root == null) {
            statusLabel.setText(Messages.NEED_PROJECT.text());
            return;
        }
        boolean reviewOnly = reviewOnlyNext;
        reviewOnlyNext = false;
        resetForRoot(root);
        AgentContext selected = reviewOnly ? null
                : selectionContext != null ? selectionContext : current.hasSelection() ? current : null;
        if (selected != null && (selected.getRoot() == null || !selected.getRoot().equals(root)
                || selected.getActiveFile() == null || !selected.getActiveFile().startsWith(root))) {
            selected = null;
        }
        AgentContext turnContext = selected != null ? selected
                : attachedContext == null ? current.withoutEditorFile() : attachedContext;
        if (turnContext.getRoot() == null || !turnContext.getRoot().equals(root)) {
            turnContext = current.withoutEditorFile();
            selected = null;
        }
        AgentContext fileAttachment = attachedContext;
        if (fileAttachment != null && (fileAttachment.getRoot() == null
                || !fileAttachment.getRoot().equals(root) || fileAttachment.getActiveFile() == null
                || !fileAttachment.getActiveFile().startsWith(root))) {
            fileAttachment = null;
        }
        attachedContext = null;
        selectionContext = null;
        updateProjectLabel(root);

        String userMessage = prompt;
        if (selected != null && selected.hasSelection()) {
            String relative = root.relativize(selected.getActiveFile()).toString().replace('\\', '/');
            userMessage += Messages.BEGIN_FRAGMENT.text() + relative + "]\n"
                    + selected.getSelectedText() + Messages.END_FRAGMENT.text();
        }
        if (fileAttachment != null && fileAttachment.getActiveFile() != null
                && fileAttachment.getActiveContent() != null) {
            String relative = root.relativize(fileAttachment.getActiveFile()).toString().replace('\\', '/');
            String activeText = fileAttachment.getActiveContent();
            if (reviewOnly) {
                activeText = numberLines(AgentTools.redactSensitiveValues(activeText));
            }
            userMessage += Messages.BEGIN_FILE.text() + relative + "]\n"
                    + activeText + Messages.END_FILE.text();
        }
        List<String> contextItems = new ArrayList<String>();
        if (fileAttachment != null && fileAttachment.getActiveFile() != null) {
            contextItems.add(Messages.FILE.text() + relativePath(root, fileAttachment.getActiveFile()));
        }
        if (selected != null && selected.hasSelection()) {
            contextItems.add(Messages.SELECTION.format(relativePath(root, selected.getActiveFile()), lineCount(selected.getSelectedText())));
        }
        setContextLabel(contextItems.isEmpty() ? Messages.ADDED_CONTEXT.text()
                : Messages.IN_PROMPT.text() + String.join("  ·  ", contextItems));
        if (history.isEmpty()) {
            history.add(systemMessage(root));
        }
        List<Map<String, Object>> prior = new ArrayList<Map<String, Object>>(history);
        input.setText("");
        append(Messages.YOU.text(), prompt);
        setRunning(true);
        statusLabel.setText(Messages.RUNNING.text());

        final AgentConfig turnConfig = config;
        final AgentContext activeContext = turnContext;
        final List<Map<String, Object>> priorMessages = prior;
        final String requestText = userMessage;
        final boolean readOnlyReview = reviewOnly;
        new SwingWorker<ChatAgent.ChatResult, Void>() {
            @Override
            protected ChatAgent.ChatResult doInBackground() throws Exception {
                return new ChatAgent(turnConfig, activeContext, readOnlyReview).run(priorMessages, requestText);
            }

            @Override
            protected void done() {
                setRunning(false);
                try {
                    ChatAgent.ChatResult result = get();
                    history.clear();
                    history.addAll(result.getHistory());
                    if (!result.getEvents().isEmpty()) {
                        append(Messages.ACTIONS.text(), String.join("\n", result.getEvents()));
                    }
                    append("LLM", result.getAnswer());
                    pending.addAll(result.getPendingEdits());
                    showPendingProposal();
                    statusLabel.setText(pending.isEmpty() ? Messages.READY.text() : Messages.PENDING.text());
                } catch (Exception e) {
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    statusLabel.setText(Messages.ERROR_PREFIX.text() + safeMessage(cause));
                    append(Messages.ERROR.text(), safeMessage(cause));
                }
            }
        }.execute();
    }

    private void configure() {
        JTextField endpoint = new JTextField(config.getEndpoint(), 42);
        JTextField model = new JTextField(config.getModel(), 28);
        JPasswordField apiKey = new JPasswordField(config.getApiKey(), 28);
        endpoint.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { apiKey.setText(""); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { apiKey.setText(""); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { apiKey.setText(""); }
        });
        JPanel form = new JPanel(new java.awt.GridLayout(0, 1, 4, 4));
        String[] languageCodes = { "auto", "ru", "en" };
        JComboBox<String> language = new JComboBox<String>(
                new String[] { Messages.AUTOMATIC.text(), "Русский", "English" });
        String initialLanguage = Messages.preference();
        for (int i = 0; i < languageCodes.length; i++) {
            if (languageCodes[i].equals(initialLanguage)) {
                language.setSelectedIndex(i);
            }
        }
        language.setEnabled(!Messages.forced());
        form.add(new JLabel(Messages.forced() ? Messages.LANGUAGE_LOCKED.text() : Messages.LANGUAGE.text()));
        form.add(language);
        form.add(new JLabel(Messages.URL.text()));
        form.add(endpoint);
        form.add(new JLabel(Messages.MODEL.text()));
        form.add(model);
        form.add(new JLabel(Messages.TOKEN.text()));
        form.add(apiKey);
        form.add(new JLabel(Messages.TOKEN_HINT.text()));
        form.add(new JLabel(Messages.SERVER_HINT.text()));
        Object[] options = { Messages.SAVE.text(), Messages.CANCEL.text() };
        int answer = JOptionPane.showOptionDialog(this, form, Messages.SETTINGS_TITLE.text(),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (answer != JOptionPane.OK_OPTION) {
            return;
        }
        String url = endpoint.getText().trim();
        String modelName = model.getText().trim();
        String key = new String(apiKey.getPassword()).trim();
        try {
            java.net.URL parsed;
            try {
                parsed = new java.net.URL(url);
            } catch (java.net.MalformedURLException e) {
                throw new IllegalArgumentException(Messages.INVALID_URL.text(), e);
            }
            if (!("https".equalsIgnoreCase(parsed.getProtocol())
                    || "http".equalsIgnoreCase(parsed.getProtocol())) || parsed.getHost().isEmpty()) {
                throw new IllegalArgumentException(Messages.INVALID_URL.text());
            }
            if (modelName.isEmpty()) {
                throw new IllegalArgumentException(Messages.NEED_MODEL.text());
            }
            boolean changedEndpoint = !url.equals(config.getEndpoint());
            config = config.with(url, modelName, key);
            if (changedEndpoint) {
                clearChat();
            }
            String choice = languageCodes[language.getSelectedIndex()];
            if (!initialLanguage.equals(choice)) {
                Messages.setLanguage(choice);
                refreshLanguage();
            }
            updateModelLabel();
            statusLabel.setText(Messages.SETTINGS_SAVED.text());
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, safeMessage(e), Messages.INVALID_SETTINGS.text(),
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void clearChat() {
        if (running) {
            return;
        }
        history.clear();
        attachedContext = null;
        selectionContext = null;
        transcript.setText("");
        workspaceTabs.setSelectedIndex(0);
        setContextLabel(Messages.NO_CONTEXT.text());
        showPendingProposal();
        statusLabel.setText(pending.isEmpty() ? Messages.CHAT_CLEARED.text() : Messages.KEPT_CHANGES.text());
    }

    private void resetForRoot(Path root) {
        if (conversationRoot != null && !conversationRoot.equals(root)) {
            history.clear();
            attachedContext = null;
            selectionContext = null;
            transcript.setText("");
            append(Messages.SYSTEM.text(), Messages.PROJECT_CHANGED.text() + root);
        }
        conversationRoot = root;
        updateProjectLabel(root);
        if (history.isEmpty()) {
            history.add(systemMessage(root));
        }
    }

    private Map<String, Object> systemMessage(Path root) {
        Map<String, Object> message = new LinkedHashMap<String, Object>();
        message.put("role", "system");
        message.put("content", Messages.systemPrompt(root.toString()));
        return message;
    }

    private static String numberLines(String source) {
        String[] lines = source.split("\\r\\n|\\n|\\r", -1);
        StringBuilder numbered = new StringBuilder(source.length() + lines.length * 6);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                numbered.append('\n');
            }
            numbered.append(i + 1).append(" | ").append(lines[i]);
        }
        return numbered.toString();
    }

    private void append(String speaker, String text) {
        StyledDocument document = transcript.getStyledDocument();
        int messageStart = document.getLength();
        try {
            document.insertString(document.getLength(), speaker + "\n", speakerStyle(speaker));
            appendMessageBody(document, text == null ? "" : text);
            document.insertString(document.getLength(), "\n", bodyStyle());
            SimpleAttributeSet messageStyle = new SimpleAttributeSet();
            StyleConstants.setSpaceAbove(messageStyle, 7.0f);
            StyleConstants.setSpaceBelow(messageStyle, 7.0f);
            StyleConstants.setLeftIndent(messageStyle, 7.0f);
            StyleConstants.setRightIndent(messageStyle, 7.0f);
            if (Messages.YOU.text().equals(speaker)) {
                StyleConstants.setBackground(messageStyle, new Color(239, 246, 254));
            } else if (Messages.ACTIONS.text().equals(speaker) || Messages.TOOL.text().equals(speaker)) {
                StyleConstants.setBackground(messageStyle, new Color(244, 246, 249));
            }
            document.setParagraphAttributes(messageStart, document.getLength() - messageStart,
                    messageStyle, false);
        } catch (BadLocationException e) {
            statusLabel.setText(Messages.RENDER_FAILED.text() + e.getMessage());
        }
        transcript.setCaretPosition(transcript.getDocument().getLength());
    }

    private Style speakerStyle(String speaker) {
        Style style = speakerStyles.get(speaker);
        if (style != null) {
            return style;
        }
        Color color;
        if (Messages.YOU.text().equals(speaker)) {
            color = new Color(40, 100, 166);
        } else if ("LLM".equals(speaker)) {
            color = new Color(42, 119, 88);
        } else if (Messages.ERROR.text().equals(speaker)) {
            color = new Color(181, 59, 59);
        } else if (Messages.ACTIONS.text().equals(speaker) || Messages.TOOL.text().equals(speaker)) {
            color = new Color(94, 111, 132);
        } else if (Messages.CHANGE.text().equals(speaker)) {
            color = new Color(112, 82, 158);
        } else {
            color = new Color(139, 103, 44);
        }
        style = transcript.addStyle("speaker-" + speaker, null);
        StyleConstants.setFontFamily(style, Font.SANS_SERIF);
        StyleConstants.setFontSize(style, 13);
        StyleConstants.setBold(style, true);
        StyleConstants.setForeground(style, color);
        speakerStyles.put(speaker, style);
        return style;
    }

    private Style bodyStyle() {
        Style style = transcript.getStyle("message-body");
        if (style == null) {
            style = transcript.addStyle("message-body", null);
            StyleConstants.setFontFamily(style, Font.SANS_SERIF);
            StyleConstants.setFontSize(style, 13);
            StyleConstants.setForeground(style, new Color(38, 48, 61));
        }
        return style;
    }

    private Style codeStyle() {
        Style style = transcript.getStyle("message-code");
        if (style == null) {
            style = transcript.addStyle("message-code", bodyStyle());
            StyleConstants.setFontFamily(style, Font.MONOSPACED);
            StyleConstants.setFontSize(style, 12);
            StyleConstants.setForeground(style, new Color(43, 62, 83));
            StyleConstants.setBackground(style, new Color(239, 243, 248));
        }
        return style;
    }

    private Style codeLanguageStyle() {
        Style style = transcript.getStyle("message-code-language");
        if (style == null) {
            style = transcript.addStyle("message-code-language", bodyStyle());
            StyleConstants.setFontFamily(style, Font.SANS_SERIF);
            StyleConstants.setFontSize(style, 10);
            StyleConstants.setBold(style, true);
            StyleConstants.setForeground(style, new Color(112, 126, 145));
        }
        return style;
    }

    private void appendMessageBody(StyledDocument document, String text) throws BadLocationException {
        int cursor = 0;
        while (cursor < text.length()) {
            int opening = text.indexOf("```", cursor);
            if (opening < 0) {
                document.insertString(document.getLength(), text.substring(cursor), bodyStyle());
                return;
            }
            if (opening > cursor) {
                document.insertString(document.getLength(), text.substring(cursor, opening), bodyStyle());
            }
            int languageEnd = text.indexOf('\n', opening + 3);
            if (languageEnd < 0) {
                document.insertString(document.getLength(), text.substring(opening), bodyStyle());
                return;
            }
            String language = text.substring(opening + 3, languageEnd).trim();
            if (!language.isEmpty()) {
                document.insertString(document.getLength(), "  " + language.toUpperCase() + "\n", codeLanguageStyle());
            }
            int codeStart = languageEnd + 1;
            int closing = text.indexOf("```", codeStart);
            if (closing < 0) {
                document.insertString(document.getLength(), text.substring(codeStart), codeStyle());
                return;
            }
            document.insertString(document.getLength(), text.substring(codeStart, closing), codeStyle());
            cursor = closing + 3;
            if (cursor < text.length() && text.charAt(cursor) == '\r') {
                cursor++;
            }
            if (cursor < text.length() && text.charAt(cursor) == '\n') {
                cursor++;
            }
        }
    }

    private void showPendingProposal() {
        int selectedIndex = changesList.getSelectedIndex();
        pendingModel.clear();
        for (PendingEdit edit : pending) {
            pendingModel.addElement(edit);
        }
        boolean hasPending = !pending.isEmpty();
        if (!hasPending && workspaceTabs.getSelectedIndex() == 1) {
            workspaceTabs.setSelectedIndex(0);
        }
        workspaceTabs.setEnabledAt(1, hasPending);
        workspaceTabs.setTitleAt(1, hasPending
                ? Messages.CHANGES_COUNT.format(pending.size()) : Messages.CHANGES.text());
        changesNotice.setVisible(hasPending);
        if (hasPending) {
            changesNoticeLabel.setText(Messages.PENDING_COUNT.format(pending.size()));
            int nextIndex = selectedIndex < 0 ? 0 : Math.min(selectedIndex, pending.size() - 1);
            changesList.setSelectedIndex(nextIndex);
        } else {
            changesList.clearSelection();
            proposalTitle.setText(Messages.SELECT_CHANGE.text());
            diff.setText(Messages.EMPTY_CHANGES.text());
        }
        applyButton.setEnabled(hasPending);
        rejectButton.setEnabled(hasPending);
        changesView.revalidate();
        changesView.repaint();
        conversationView.revalidate();
        conversationView.repaint();
    }

    private void showSelectedProposal() {
        int index = changesList.getSelectedIndex();
        if (index < 0 || index >= pending.size()) {
            return;
        }
        PendingEdit edit = pending.get(index);
        proposalTitle.setText(proposalSummary(edit));
        diff.setLineWrap(edit.isAddLibrary());
        if (edit.isJaxwsSupport()) {
            String path = relativePath(edit.getRoot(), edit.getFile());
            StringBuilder details = new StringBuilder();
            details.append(Messages.ADD_TECH.text()).append(edit.getTechnologyKey())
                    .append(Messages.KEEP_TECH.text());
            if (edit.isCreateFile()) {
                details.append(Messages.CREATE_DESCRIPTOR.text()).append(path).append("\n\n")
                        .append(makeDiff(path, "", edit.getNewText(), true));
            } else {
                details.append(Messages.KEEP_DESCRIPTOR.text()).append(path).append('\n');
            }
            diff.setText(details.toString());
        } else if (edit.isAddLibrary()) {
            diff.setText(edit.getLibraryDetails());
        } else {
            String path = relativePath(edit.getRoot(), edit.getFile());
            diff.setText(makeDiff(path, edit.getOldText(), edit.getNewText(), edit.isCreateFile()));
        }
        diff.setCaretPosition(0);
    }

    private String proposalSummary(PendingEdit edit) {
        String projectName = edit.getRoot().getFileName() == null
                ? edit.getRoot().toString() : edit.getRoot().getFileName().toString();
        String action;
        if (edit.isJaxwsSupport()) {
            action = Messages.CONFIGURE_JAXWS.text();
        } else if (edit.isAddLibrary()) {
            action = Messages.LIBRARY.text() + edit.getLibraryName();
        } else {
            String path = relativePath(edit.getRoot(), edit.getFile());
            action = (edit.isCreateFile() ? Messages.CREATE.text() : Messages.EDIT.text()) + compactPath(path, 34);
        }
        return projectName + " · " + action;
    }

    private String proposalDescription(PendingEdit edit) {
        if (edit.isAddLibrary()) {
            return edit.getLibraryDetails();
        }
        return edit.getFile() == null ? edit.getRoot().toString()
                : edit.getRoot().resolve(edit.getRoot().relativize(edit.getFile())).toString();
    }

    private void applyCurrentProposal() {
        if (pending.isEmpty()) {
            return;
        }
        try {
            int index = changesList.getSelectedIndex();
            if (index < 0 || index >= pending.size()) {
                index = 0;
            }
            PendingEdit edit = pending.get(index);
            String result = AgentTools.apply(edit);
            pending.remove(index);
            String detail = result;
            append(Messages.CHANGE.text(), detail);
            statusLabel.setText(detail);
            showPendingProposal();
        } catch (IOException e) {
            statusLabel.setText(Messages.NOT_APPLIED.text() + safeMessage(e));
        }
    }

    private void discardCurrentProposal() {
        if (!pending.isEmpty()) {
            int index = changesList.getSelectedIndex();
            if (index < 0 || index >= pending.size()) {
                index = 0;
            }
            pending.remove(index);
        }
        showPendingProposal();
        statusLabel.setText(Messages.REJECTED.text());
    }

    private void updateProjectLabel(Path root) {
        if (root == null) {
            scopeLabel.setText(Messages.OPEN_PROJECT.text());
            scopeLabel.setToolTipText(Messages.PROJECT_HINT.text());
            return;
        }
        String name = root.getFileName() == null ? root.toString() : root.getFileName().toString();
        scopeLabel.setText(Messages.PROJECT.text() + name);
        scopeLabel.setToolTipText(root.toString());
    }

    private void updateModelLabel() {
        String provider;
        try {
            String host = new java.net.URL(config.getEndpoint()).getHost();
            provider = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host)
                    ? "Ollama" : host;
        } catch (Exception e) {
            provider = "LLM";
        }
        modelLabel.setText(provider + " · " + config.getModel());
        modelLabel.setToolTipText(Messages.PROVIDER.text() + config.getEndpoint());
    }

    private void setContextLabel(String text) {
        contextLabel.setText(compactPath(text, 100));
        contextLabel.setToolTipText(text);
    }

    private static String relativePath(Path root, Path file) {
        if (root == null || file == null) {
            return "";
        }
        try {
            return root.relativize(file).toString().replace('\\', '/');
        } catch (IllegalArgumentException e) {
            return file.toString();
        }
    }

    private static String compactPath(String path, int maxLength) {
        if (path == null || path.length() <= maxLength) {
            return path;
        }
        int keep = Math.max(8, (maxLength - 3) / 2);
        return path.substring(0, keep) + "…" + path.substring(path.length() - keep);
    }

    private static int lineCount(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int count = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                count++;
            } else if (text.charAt(i) == '\r'
                    && (i + 1 == text.length() || text.charAt(i + 1) != '\n')) {
                count++;
            }
        }
        return count;
    }

    private static String makeDiff(String path, String oldText, String newText, boolean createFile) {
        StringBuilder result = new StringBuilder();
        result.append(createFile ? "--- /dev/null\n" : "--- a/" + path + "\n");
        result.append("+++ b/").append(path).append('\n');
        if (!createFile) {
            for (String line : oldText.split("\\r?\\n", -1)) {
                result.append("- ").append(line).append('\n');
            }
        }
        for (String line : newText.split("\\r?\\n", -1)) {
            result.append("+ ").append(line).append('\n');
        }
        return result.toString();
    }

    private static String safeMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.trim().isEmpty() ? error.getClass().getSimpleName() : message;
    }
}
