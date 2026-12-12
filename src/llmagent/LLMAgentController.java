package llmagent;

import java.awt.Dimension;
import java.awt.Frame;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.Action;
import javax.swing.JOptionPane;
import javax.swing.JDialog;
import javax.swing.WindowConstants;

import oracle.ide.Context;
import oracle.ide.Ide;
import oracle.ide.controller.IdeAction;
import oracle.ide.controller.TriggerController;

public final class LLMAgentController implements TriggerController {
    private static final Logger LOGGER = Logger.getLogger(LLMAgentController.class.getName());
    private static final String COMMAND = "llm.agent.open";
    private static final String REWRITE_COMMAND = "llm.agent.rewrite.selection";
    private static JDialog agentDialog;

    public LLMAgentController() {
        javax.swing.SwingUtilities.invokeLater(LLMAgentController::refreshLanguage);
    }

    static void refreshLanguage() {
        if (agentDialog != null) {
            agentDialog.setTitle(Messages.TITLE.text());
        }
        updateLabel(IdeAction.find(COMMAND), Messages.OPEN);
        updateLabel(IdeAction.find(REWRITE_COMMAND), Messages.REWRITE);
    }

    private static void updateLabel(IdeAction action, Messages label) {
        if (action != null && !label.text().equals(action.getValue(Action.NAME))) {
            action.putValueDirectly(Action.NAME, label.text());
        }
    }

    @Override
    public boolean handleEvent(IdeAction action, Context context) {
        if (!isOpenAction(action) && !isRewriteAction(action)) {
            return false;
        }

        boolean rewriteSelection = isRewriteAction(action);
        LOGGER.info(rewriteSelection ? "Rewrite selected code action invoked" : "Open action invoked");
        try {
            AgentPanel panel = AgentPanel.getInstance();
            if (rewriteSelection) {
                panel.captureSelection(AgentContext.capture(context));
            }
            showWindow();
            panel.focusPrompt();
        } catch (RuntimeException e) {
            LOGGER.log(Level.SEVERE, "Could not open LLM Agent", e);
            JOptionPane.showMessageDialog(Ide.getMainWindow(),
                    Messages.OPEN_FAILED.text() + e.getMessage()
                            + Messages.LOG_HINT.text(),
                    "JDevMate", JOptionPane.ERROR_MESSAGE);
        }
        return true;
    }

    private void showWindow() {
        Frame owner = Ide.getMainWindow();
        if (owner == null) {
            throw new IllegalStateException(Messages.NOT_READY.text());
        }
        if (agentDialog == null || !agentDialog.isDisplayable()) {
            agentDialog = new JDialog(owner, Messages.TITLE.text(), false);
            agentDialog.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
            agentDialog.setContentPane(AgentPanel.getInstance());
            agentDialog.setMinimumSize(new Dimension(850, 620));
            agentDialog.setSize(1100, 780);
            agentDialog.setLocationRelativeTo(owner);
        }
        agentDialog.setVisible(true);
        agentDialog.toFront();
        agentDialog.requestFocus();
        LOGGER.info("LLM Agent window shown");
    }

    @Override
    public boolean update(IdeAction action, Context context) {
        if (isRewriteAction(action)) {
            updateLabel(action, Messages.REWRITE);
            action.setEnabled(AgentContext.hasSelection(context));
            return true;
        }
        if (!isOpenAction(action)) {
            return false;
        }
        updateLabel(action, Messages.OPEN);
        action.setEnabled(true);
        return true;
    }

    @Override
    public Object getInvalidStateMessage(IdeAction action, Context context) {
        if (isRewriteAction(action)) {
            return Messages.SELECT_CODE.text();
        }
        return Messages.UNAVAILABLE.text();
    }

    private boolean isRewriteAction(IdeAction action) {
        return action.getCommandId() == Ide.findOrCreateCmdID(REWRITE_COMMAND);
    }

    private boolean isOpenAction(IdeAction action) {
        return action.getCommandId() == Ide.findOrCreateCmdID(COMMAND);
    }
}
