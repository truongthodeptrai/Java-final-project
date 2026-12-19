package user;

import common.CryptoUtil;
import user.dao.GroupDAO;
import user.dao.MessageDAO;
import user.service.ChatClient;
import user.service.GroupEncryptionService;
import user.service.UserSession;

import javax.crypto.SecretKey;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.security.PrivateKey;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Khung trò chuyện trung tâm (ChatAreaPanel)
 * Kết nối trực tiếp PostgreSQL ({@link MessageDAO}) và TCP Socket realtime ({@link ChatClient}):
 * - Header (ChatHeaderPanel): Tên, Badge E2EE, Bộ nút công cụ
 * - Thanh tìm kiếm (ChatSearchBar): Tìm trong cuộc chat hiện tại, highlight & cuộn Lên/Xuống (U11f)
 * - Lịch sử tin nhắn: Tải từ DB, xóa 1/nhiều tin per-user qua {@code message_deletions} (U11e),
 *   xóa toàn bộ lịch sử per-user qua {@code conversation_clears} (U11d)
 * - Thanh nhập liệu (ChatInputArea): Gửi tin lưu DB + Socket realtime (U11a–c) & Trợ lý AI (U11h)
 */
public class ChatAreaPanel extends JPanel {

    public interface ChatAreaListener {
        void onMessageSent(ChatDataModels.Conversation conversation, String message);
        void onToggleDetails();
        void onSpamReported(ChatDataModels.Conversation conversation);
        default void onConversationUpdated(ChatDataModels.Conversation conversation) {}
    }

    private static final int LLM_CONTEXT_MESSAGE_LIMIT = 10;

    private final ChatAreaListener listener;
    private final MessageDAO messageDAO = new MessageDAO();
    private final GroupDAO groupDAO = new GroupDAO();
    private final AtomicLong historyLoadSequence = new AtomicLong(0);
    private ChatDataModels.Conversation currentConversation;

    // Các thành phần module
    private ChatHeaderPanel headerPanel;
    private ChatSearchBar searchBar;
    private JPanel messagesPanel;
    private JScrollPane messagesScrollPane;
    private ChatInputArea inputArea;

    // Quản lý tìm kiếm trong đoạn chat (U11f)
    private final List<ChatMessageBubble> bubbleList = new ArrayList<>();
    private final List<Integer> matchedBubbleIndices = new ArrayList<>();
    private int currentMatchPointer = -1;
    private String activeSearchKeyword = "";

    public ChatAreaPanel(ChatAreaListener listener) {
        this.listener = listener;
        initComponents();
        setupShortcuts();
    }

    private void initComponents() {
        setLayout(new BorderLayout());
        setBackground(UserUITheme.COLOR_BACKGROUND);

        // 1. HEADER KHUNG CHAT & THANH TÌM KIẾM
        JPanel topContainer = new JPanel();
        topContainer.setLayout(new BoxLayout(topContainer, BoxLayout.Y_AXIS));
        topContainer.setOpaque(false);

        headerPanel = new ChatHeaderPanel(new ChatHeaderPanel.HeaderListener() {
            @Override
            public void onToggleSearch() {
                toggleSearchBar();
            }

            @Override
            public void onClearHistory() {
                handleClearHistory();
            }

            @Override
            public void onReportSpam() {
                handleReportSpam();
            }

            @Override
            public void onToggleDetails() {
                if (listener != null) listener.onToggleDetails();
            }
        });
        topContainer.add(headerPanel);

        // Thanh tìm kiếm trong lịch sử chat hiện tại (U11f)
        searchBar = new ChatSearchBar(new ChatSearchBar.SearchListener() {
            @Override
            public void onSearch(String keyword) {
                performSearch(keyword);
            }

            @Override
            public void onNavigateNext() {
                navigateMatch(1);
            }

            @Override
            public void onNavigatePrev() {
                navigateMatch(-1);
            }

            @Override
            public void onCloseSearch() {
                closeSearchBar();
            }
        });
        searchBar.setVisible(false);
        topContainer.add(searchBar);

        add(topContainer, BorderLayout.NORTH);

        // 2. VÙNG LỊCH SỬ TIN NHẮN (JSCROLLPANE)
        messagesPanel = new ScrollableMessagesPanel();
        messagesPanel.setLayout(new BoxLayout(messagesPanel, BoxLayout.Y_AXIS));
        messagesPanel.setBackground(UserUITheme.COLOR_BACKGROUND);
        messagesPanel.setBorder(new EmptyBorder(8, 12, 8, 12));

        messagesScrollPane = new JScrollPane(messagesPanel);
        messagesScrollPane.setBorder(null);
        messagesScrollPane.setBackground(UserUITheme.COLOR_BACKGROUND);
        messagesScrollPane.getViewport().setBackground(UserUITheme.COLOR_BACKGROUND);
        messagesScrollPane.getVerticalScrollBar().setUnitIncrement(16);
        messagesScrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

        add(messagesScrollPane, BorderLayout.CENTER);

        // 3. THANH NHẬP LIỆU BÊN DƯỚI & NÚT AI (U11h)
        inputArea = new ChatInputArea(new ChatInputArea.InputListener() {
            @Override
            public void onSendMessage(String text) {
                sendMessage(text);
            }

            @Override
            public void onOpenLlmAssist(String currentDraft) {
                openLlmAssistDialog(currentDraft);
            }

            @Override
            public void onAttachFile() {
                JFileChooser chooser = new JFileChooser();
                if (chooser.showOpenDialog(ChatAreaPanel.this) == JFileChooser.APPROVE_OPTION) {
                    sendMessage("[Tệp đính kèm: " + chooser.getSelectedFile().getName() + "]");
                }
            }

            @Override
            public void onAttachImage() {
                JOptionPane.showMessageDialog(ChatAreaPanel.this, "Đã chọn chức năng gửi ảnh.", "Gửi hình ảnh", JOptionPane.INFORMATION_MESSAGE);
            }
        });
        inputArea.setInputEnabled(false);
        add(inputArea, BorderLayout.SOUTH);

        renderEmptyState("Chọn một cuộc trò chuyện để bắt đầu nhắn tin.");
    }

    /**
     * Đăng ký phím tắt Ctrl+F để mở thanh tìm kiếm trong cuộc chat hiện tại (U11f).
     */
    private void setupShortcuts() {
        KeyStroke ctrlF = KeyStroke.getKeyStroke(KeyEvent.VK_F, KeyEvent.CTRL_DOWN_MASK);
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(ctrlF, "actionCtrlF");
        getActionMap().put("actionCtrlF", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                openSearchBar();
            }
        });
    }

    /**
     * Mở và focus thanh tìm kiếm trong cuộc trò chuyện hiện tại (Ctrl+F — U11f).
     */
    public void openSearchBar() {
        if (currentConversation == null) {
            return;
        }
        if (!searchBar.isVisible()) {
            searchBar.setVisible(true);
            revalidate();
            repaint();
        }
        searchBar.focusAndSelect();
    }

    /**
     * Đóng thanh tìm kiếm và xóa toàn bộ highlight.
     */
    public void closeSearchBar() {
        if (searchBar.isVisible()) {
            searchBar.setVisible(false);
        }
        searchBar.clearKeyword();
        resetSearchState();
        revalidate();
        repaint();
    }

    /**
     * Chuyển sang hội thoại chỉ định và tự động nạp lịch sử tin nhắn thật từ PostgreSQL (U11c).
     */
    public void setConversation(ChatDataModels.Conversation conv) {
        loadConversationFromDatabase(conv, null, -1, null);
    }

    /**
     * Nạp lịch sử tin nhắn thật của hội thoại từ PostgreSQL rồi cuộn tới tin nhắn mục tiêu (nếu có).
     *
     * @param conv                 cuộc trò chuyện cần mở.
     * @param highlightMessageDbId ID tin nhắn trong bảng {@code messages} cần cuộn & highlight (hoặc {@code null}).
     * @param fallbackIndex        chỉ số tin nhắn dự phòng khi chạy offline / không có {@code dbId}.
     * @param highlightKeyword     từ khóa tìm kiếm để tô sáng thêm trong bong bóng (có thể {@code null}).
     */
    public void loadConversationFromDatabase(ChatDataModels.Conversation conv,
                                             Long highlightMessageDbId,
                                             int fallbackIndex,
                                             String highlightKeyword) {
        this.currentConversation = conv;
        headerPanel.updateConversation(conv);
        inputArea.setInputEnabled(conv != null);
        resetSearchState();
        if (searchBar.isVisible()) {
            searchBar.setVisible(false);
            searchBar.clearKeyword();
        }

        if (conv == null) {
            historyLoadSequence.incrementAndGet();
            renderEmptyState("Chọn một cuộc trò chuyện để bắt đầu nhắn tin.");
            return;
        }

        long currentUserId = UserSession.getInstance().getCurrentUserId();
        boolean hasDbTarget = currentUserId > 0
                && ((conv.isGroup() && conv.getGroupId() > 0) || (!conv.isGroup() && conv.getPartnerId() > 0));

        if (!hasDbTarget) {
            // Chế độ preview không đăng nhập (ví dụ TestScreens)
            renderMessages(highlightMessageDbId == null && fallbackIndex < 0);
            applyPostLoadHighlight(highlightMessageDbId, fallbackIndex, highlightKeyword);
            return;
        }

        final long seq = historyLoadSequence.incrementAndGet();
        if (!conv.getMessages().isEmpty()) {
            renderMessages(highlightMessageDbId == null && fallbackIndex < 0);
        } else {
            renderEmptyState("Đang tải lịch sử tin nhắn...");
        }

        final boolean isGroup = conv.isGroup();
        final long targetId = isGroup ? conv.getGroupId() : conv.getPartnerId();

        SwingWorker<List<ChatDataModels.ChatMessage>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<ChatDataModels.ChatMessage> doInBackground() throws Exception {
                if (isGroup) {
                    return messageDAO.getGroupMessages(currentUserId, targetId);
                }
                return messageDAO.getDirectMessages(currentUserId, targetId);
            }

            @Override
            protected void done() {
                if (seq != historyLoadSequence.get() || currentConversation != conv) {
                    return;
                }
                try {
                    List<ChatDataModels.ChatMessage> loaded = get();
                    conv.setMessages(new ArrayList<>(loaded));
                    conv.setMessagesLoaded(true);
                    syncConversationLastPreviewFromMessages(conv);

                    boolean shouldScrollBottom = (highlightMessageDbId == null || highlightMessageDbId <= 0)
                            && fallbackIndex < 0;
                    renderMessages(shouldScrollBottom);

                    if (!shouldScrollBottom) {
                        applyPostLoadHighlight(highlightMessageDbId, fallbackIndex, highlightKeyword);
                    }

                    if (listener != null) {
                        listener.onConversationUpdated(conv);
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    String detail = (cause != null && cause.getMessage() != null)
                            ? cause.getMessage()
                            : "Không thể tải lịch sử trò chuyện từ cơ sở dữ liệu.";
                    renderEmptyState("Lỗi tải lịch sử: " + detail);
                }
            }
        };
        worker.execute();
    }

    private void applyPostLoadHighlight(Long highlightMessageDbId, int fallbackIndex, String highlightKeyword) {
        if (highlightMessageDbId != null && highlightMessageDbId > 0) {
            scrollToAndHighlightMessageById(highlightMessageDbId, highlightKeyword);
        } else if (fallbackIndex >= 0) {
            scrollToAndHighlightMessage(fallbackIndex, highlightKeyword);
        }
    }

    private void renderEmptyState(String message) {
        messagesPanel.removeAll();
        bubbleList.clear();

        JPanel emptyBox = new JPanel(new GridBagLayout());
        emptyBox.setOpaque(false);
        JLabel lblEmpty = new JLabel(message);
        lblEmpty.setFont(UserUITheme.FONT_BODY);
        lblEmpty.setForeground(UserUITheme.COLOR_TEXT_MUTED);
        emptyBox.add(lblEmpty);
        messagesPanel.add(emptyBox);

        messagesPanel.revalidate();
        messagesPanel.repaint();
    }

    /**
     * Vẽ lại toàn bộ danh sách bong bóng tin nhắn và cuộn xuống cuối.
     */
    public void renderMessages() {
        renderMessages(true);
    }

    /**
     * Vẽ lại toàn bộ danh sách bong bóng tin nhắn, tùy chọn cuộn xuống cuối.
     */
    public void renderMessages(boolean scrollToBottom) {
        messagesPanel.removeAll();
        bubbleList.clear();

        if (currentConversation == null) {
            renderEmptyState("Chọn một cuộc trò chuyện để bắt đầu nhắn tin.");
            return;
        }

        if (currentConversation.getMessages().isEmpty()) {
            renderEmptyState("Chưa có tin nhắn nào. Hãy gửi lời chào đầu tiên!");
            return;
        }

        String lastDateLabel = null;
        ChatDataModels.ChatMessage prevMsg = null;
        for (ChatDataModels.ChatMessage msg : currentConversation.getMessages()) {
            String dateLabel = MessageDAO.formatDateDivider(msg.getSentAt());
            if (!dateLabel.equals(lastDateLabel)) {
                boolean isFirstDivider = (lastDateLabel == null);
                lastDateLabel = dateLabel;
                prevMsg = null;

                JPanel dateDivider = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0)) {
                    @Override
                    public Dimension getMaximumSize() {
                        Dimension pref = getPreferredSize();
                        return new Dimension(Integer.MAX_VALUE, pref.height);
                    }
                };
                dateDivider.setOpaque(false);
                dateDivider.setAlignmentX(Component.LEFT_ALIGNMENT);
                dateDivider.setBorder(new EmptyBorder(isFirstDivider ? 2 : 8, 0, 6, 0));

                JLabel lblDate = new JLabel("— " + dateLabel + " —");
                lblDate.setFont(UserUITheme.FONT_TIMESTAMP);
                lblDate.setForeground(UserUITheme.COLOR_TEXT_MUTED);
                dateDivider.add(lblDate);
                messagesPanel.add(dateDivider);
            }

            if (prevMsg != null) {
                boolean sameSender = (prevMsg.isSelf() == msg.isSelf())
                        && (msg.isSelf() || Objects.equals(prevMsg.getSenderName(), msg.getSenderName()));
                messagesPanel.add(Box.createVerticalStrut(sameSender ? 1 : 4));
            }

            ChatMessageBubble bubble = createBubble(msg);
            bubbleList.add(bubble);
            messagesPanel.add(bubble);
            prevMsg = msg;
        }

        // Hút toàn bộ khoảng trống dọc thừa xuống dưới cùng để các tin nhắn xếp sát nhau gọn gàng
        messagesPanel.add(Box.createVerticalGlue());

        messagesPanel.revalidate();
        messagesPanel.repaint();

        if (scrollToBottom) {
            SwingUtilities.invokeLater(() -> {
                JScrollBar vBar = messagesScrollPane.getVerticalScrollBar();
                vBar.setValue(vBar.getMaximum());
            });
        }
    }

    private ChatMessageBubble createBubble(ChatDataModels.ChatMessage msg) {
        return new ChatMessageBubble(msg, new ChatMessageBubble.BubbleListener() {
            @Override
            public void onDeleteMessage(ChatDataModels.ChatMessage m) {
                deleteSingleMessage(m);
            }

            @Override
            public void onReplyMessage(ChatDataModels.ChatMessage m) {
                String sender = m.isSelf() ? "Bạn" : m.getSenderName();
                String content = m.getContent() != null ? m.getContent() : "";
                inputArea.setInputText(">> [" + sender + "]: "
                        + (content.length() > 25 ? content.substring(0, 22) + "..." : content) + " \n");
            }

            @Override
            public void onForwardMessage(ChatDataModels.ChatMessage m) {
                JOptionPane.showMessageDialog(ChatAreaPanel.this,
                        "Đã chọn chuyển tiếp tin nhắn:\n\"" + m.getContent() + "\"",
                        "Chuyển tiếp tin nhắn", JOptionPane.INFORMATION_MESSAGE);
            }

            @Override
            public void onPinMessage(ChatDataModels.ChatMessage m) {
                JOptionPane.showMessageDialog(ChatAreaPanel.this,
                        "Đã ghim tin nhắn lên đầu cuộc trò chuyện:\n\"" + m.getContent() + "\"",
                        "Ghim tin nhắn", JOptionPane.INFORMATION_MESSAGE);
            }

            @Override
            public void onDeleteMultipleRequested() {
                openDeleteMultipleMessagesDialog();
            }
        });
    }

    /**
     * Thêm một tin nhắn realtime vừa nhận từ Socket vào cuộc trò chuyện tương ứng (tránh trùng lặp theo {@code dbId}).
     */
    public void appendRealtimeMessage(ChatDataModels.Conversation targetConv, ChatDataModels.ChatMessage incomingMsg) {
        if (targetConv == null || incomingMsg == null) {
            return;
        }
        if (incomingMsg.getDbId() > 0) {
            for (ChatDataModels.ChatMessage existing : targetConv.getMessages()) {
                if (existing.getDbId() == incomingMsg.getDbId()) {
                    return;
                }
            }
        }
        targetConv.getMessages().add(incomingMsg);
        if (currentConversation == targetConv) {
            boolean keepSearchView = searchBar.isVisible() && !activeSearchKeyword.isEmpty();
            renderMessages(!keepSearchView);
            if (keepSearchView) {
                performSearch(activeSearchKeyword);
            }
        }
    }

    /**
     * Xóa 1 tin nhắn cụ thể ở phía người dùng hiện tại qua bảng {@code message_deletions} (U11e).
     * Không xóa cứng bảng {@code messages}.
     */
    private void deleteSingleMessage(ChatDataModels.ChatMessage msg) {
        if (currentConversation == null || msg == null) return;

        final ChatDataModels.Conversation targetConv = currentConversation;
        long currentUserId = UserSession.getInstance().getCurrentUserId();

        if (currentUserId <= 0 || msg.getDbId() <= 0) {
            targetConv.getMessages().remove(msg);
            syncConversationLastPreviewFromMessages(targetConv);
            if (currentConversation == targetConv) {
                renderMessages(false);
            }
            if (listener != null) listener.onConversationUpdated(targetConv);
            return;
        }

        SwingWorker<Void, Void> worker = new SwingWorker<>() {
            @Override
            protected Void doInBackground() throws Exception {
                messageDAO.deleteMessageForUser(currentUserId, msg.getDbId());
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    targetConv.getMessages().remove(msg);
                    syncConversationLastPreviewFromMessages(targetConv);
                    if (currentConversation == targetConv) {
                        renderMessages(false);
                    }
                    if (listener != null) {
                        listener.onConversationUpdated(targetConv);
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    JOptionPane.showMessageDialog(
                            ChatAreaPanel.this,
                            "Không thể xóa tin nhắn:\n" + (cause != null ? cause.getMessage() : ex.getMessage()),
                            "Lỗi hệ thống",
                            JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        };
        worker.execute();
    }

    /**
     * Hộp thoại chọn và xóa một hoặc nhiều dòng tin nhắn ở phía người dùng hiện tại (U11e).
     */
    public void openDeleteMultipleMessagesDialog() {
        if (currentConversation == null || currentConversation.getMessages().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Không có tin nhắn nào trong cuộc trò chuyện để xóa.", "Thông báo", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        final ChatDataModels.Conversation targetConv = currentConversation;
        Window parentWindow = SwingUtilities.getWindowAncestor(this);
        JDialog dialog = new JDialog(parentWindow, "Chọn một hoặc nhiều tin nhắn cần xóa (U11e)", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setSize(520, 500);
        dialog.setLocationRelativeTo(parentWindow);
        dialog.setLayout(new BorderLayout());

        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UserUITheme.COLOR_SIDEBAR);
        header.setBorder(new EmptyBorder(14, 18, 14, 18));
        JLabel lblTitle = new JLabel("Chọn các dòng tin nhắn cần xóa ở phía bạn");
        lblTitle.setFont(UserUITheme.FONT_TITLE_SMALL);
        lblTitle.setForeground(Color.WHITE);
        header.add(lblTitle, BorderLayout.WEST);
        dialog.add(header, BorderLayout.NORTH);

        JPanel listPanel = new JPanel();
        listPanel.setLayout(new BoxLayout(listPanel, BoxLayout.Y_AXIS));
        listPanel.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
        listPanel.setBorder(new EmptyBorder(10, 14, 10, 14));

        List<JCheckBox> checkBoxes = new ArrayList<>();
        List<ChatDataModels.ChatMessage> snapshot = new ArrayList<>(targetConv.getMessages());

        for (ChatDataModels.ChatMessage m : snapshot) {
            String sender = m.isSelf() ? "Bạn" : (m.getSenderName() != null ? m.getSenderName() : "Người dùng");
            String rawContent = m.getContent() != null ? m.getContent() : "";
            String snippet = rawContent.length() > 60 ? rawContent.substring(0, 57) + "..." : rawContent;
            String labelText = "<html><b>" + escapeHtml(sender) + "</b> (" + escapeHtml(m.getTimestamp()) + "): "
                    + escapeHtml(snippet) + "</html>";
            JCheckBox chk = new JCheckBox(labelText);
            chk.setFont(UserUITheme.FONT_BODY);
            chk.setOpaque(false);
            chk.setBorder(new EmptyBorder(6, 4, 6, 4));
            checkBoxes.add(chk);
            listPanel.add(chk);
        }

        JScrollPane scroll = new JScrollPane(listPanel);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(14);
        dialog.add(scroll, BorderLayout.CENTER);

        JPanel bottomBar = new JPanel(new BorderLayout());
        bottomBar.setBackground(UserUITheme.COLOR_BACKGROUND);
        bottomBar.setBorder(new EmptyBorder(10, 14, 10, 14));

        JCheckBox chkSelectAll = new JCheckBox("Chọn tất cả");
        chkSelectAll.setFont(UserUITheme.FONT_SMALL_BOLD);
        chkSelectAll.setOpaque(false);
        chkSelectAll.addActionListener(e -> {
            boolean sel = chkSelectAll.isSelected();
            for (JCheckBox cb : checkBoxes) cb.setSelected(sel);
        });
        bottomBar.add(chkSelectAll, BorderLayout.WEST);

        JPanel btnBox = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btnBox.setOpaque(false);

        JButton btnCancel = new JButton("Hủy bỏ");
        btnCancel.setFont(UserUITheme.FONT_SMALL);
        btnCancel.addActionListener(e -> dialog.dispose());

        JButton btnDeleteSelected = new JButton("Xóa đã chọn");
        btnDeleteSelected.setFont(UserUITheme.FONT_SMALL_BOLD);
        btnDeleteSelected.setForeground(Color.WHITE);
        btnDeleteSelected.setBackground(UserUITheme.COLOR_DANGER);
        btnDeleteSelected.setFocusPainted(false);
        btnDeleteSelected.setBorderPainted(false);
        btnDeleteSelected.setBorder(new EmptyBorder(6, 14, 6, 14));
        btnDeleteSelected.addActionListener(e -> {
            List<ChatDataModels.ChatMessage> toRemove = new ArrayList<>();
            List<Long> dbIds = new ArrayList<>();
            for (int i = 0; i < checkBoxes.size(); i++) {
                if (checkBoxes.get(i).isSelected()) {
                    ChatDataModels.ChatMessage m = snapshot.get(i);
                    toRemove.add(m);
                    if (m.getDbId() > 0) {
                        dbIds.add(m.getDbId());
                    }
                }
            }

            if (toRemove.isEmpty()) {
                JOptionPane.showMessageDialog(dialog, "Vui lòng chọn ít nhất 1 tin nhắn để xóa!", "Thông báo", JOptionPane.WARNING_MESSAGE);
                return;
            }

            int confirm = JOptionPane.showConfirmDialog(
                    dialog,
                    "Bạn có chắc muốn xóa " + toRemove.size() + " tin nhắn đã chọn ở phía bạn?",
                    "Xác nhận xóa",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE
            );

            if (confirm != JOptionPane.YES_OPTION) {
                return;
            }

            long currentUserId = UserSession.getInstance().getCurrentUserId();
            if (currentUserId <= 0 || dbIds.isEmpty()) {
                targetConv.getMessages().removeAll(toRemove);
                syncConversationLastPreviewFromMessages(targetConv);
                if (currentConversation == targetConv) {
                    renderMessages(false);
                }
                if (listener != null) listener.onConversationUpdated(targetConv);
                dialog.dispose();
                JOptionPane.showMessageDialog(ChatAreaPanel.this,
                        "Đã xóa " + toRemove.size() + " tin nhắn thành công!",
                        "Thông báo", JOptionPane.INFORMATION_MESSAGE);
                return;
            }

            btnDeleteSelected.setEnabled(false);
            SwingWorker<Void, Void> worker = new SwingWorker<>() {
                @Override
                protected Void doInBackground() throws Exception {
                    messageDAO.deleteMessagesForUser(currentUserId, dbIds);
                    return null;
                }

                @Override
                protected void done() {
                    btnDeleteSelected.setEnabled(true);
                    try {
                        get();
                        targetConv.getMessages().removeAll(toRemove);
                        syncConversationLastPreviewFromMessages(targetConv);
                        if (currentConversation == targetConv) {
                            renderMessages(false);
                        }
                        if (listener != null) {
                            listener.onConversationUpdated(targetConv);
                        }
                        dialog.dispose();
                        JOptionPane.showMessageDialog(ChatAreaPanel.this,
                                "Đã xóa " + toRemove.size() + " tin nhắn ở phía bạn!",
                                "Thông báo", JOptionPane.INFORMATION_MESSAGE);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    } catch (ExecutionException ex) {
                        Throwable cause = ex.getCause();
                        JOptionPane.showMessageDialog(
                                dialog,
                                "Không thể xóa các tin nhắn đã chọn:\n" + (cause != null ? cause.getMessage() : ex.getMessage()),
                                "Lỗi hệ thống",
                                JOptionPane.ERROR_MESSAGE
                        );
                    }
                }
            };
            worker.execute();
        });

        btnBox.add(btnCancel);
        btnBox.add(btnDeleteSelected);
        bottomBar.add(btnBox, BorderLayout.EAST);

        dialog.add(bottomBar, BorderLayout.SOUTH);
        dialog.setVisible(true);
    }

    /**
     * Bật/Tắt thanh tìm kiếm
     */
    private void toggleSearchBar() {
        if (searchBar.isVisible()) {
            closeSearchBar();
        } else {
            openSearchBar();
        }
    }

    /**
     * Thực hiện tìm kiếm tin nhắn theo từ khóa trong cuộc trò chuyện hiện tại (U11f).
     */
    private void performSearch(String keyword) {
        clearHighlights();
        matchedBubbleIndices.clear();
        currentMatchPointer = -1;
        activeSearchKeyword = (keyword != null) ? keyword.trim() : "";

        if (activeSearchKeyword.isEmpty()) {
            searchBar.resetStatus();
            return;
        }

        for (int i = 0; i < bubbleList.size(); i++) {
            if (bubbleList.get(i).matchesKeyword(activeSearchKeyword)) {
                matchedBubbleIndices.add(i);
            }
        }

        if (matchedBubbleIndices.isEmpty()) {
            searchBar.updateMatchStatus(-1, 0);
        } else {
            currentMatchPointer = 0;
            focusMatchedBubble(currentMatchPointer);
            searchBar.updateMatchStatus(currentMatchPointer, matchedBubbleIndices.size());
        }
    }

    /**
     * Điều hướng Lên (-1) / Xuống (+1) qua các kết quả khớp từ khóa.
     */
    private void navigateMatch(int direction) {
        if (matchedBubbleIndices.isEmpty()) return;

        currentMatchPointer += direction;
        if (currentMatchPointer >= matchedBubbleIndices.size()) {
            currentMatchPointer = 0;
        } else if (currentMatchPointer < 0) {
            currentMatchPointer = matchedBubbleIndices.size() - 1;
        }

        focusMatchedBubble(currentMatchPointer);
        searchBar.updateMatchStatus(currentMatchPointer, matchedBubbleIndices.size());
    }

    private void focusMatchedBubble(int pointerIndex) {
        clearHighlights();
        if (pointerIndex < 0 || pointerIndex >= matchedBubbleIndices.size()) {
            return;
        }
        int activeBubbleIdx = matchedBubbleIndices.get(pointerIndex);
        for (int idx : matchedBubbleIndices) {
            boolean isCurrent = (idx == activeBubbleIdx);
            bubbleList.get(idx).setSearchHighlight(isCurrent, activeSearchKeyword);
        }
        scrollBubbleIntoCenter(bubbleList.get(activeBubbleIdx));
    }

    private void scrollBubbleIntoCenter(ChatMessageBubble bubble) {
        if (bubble == null) return;
        SwingUtilities.invokeLater(() -> {
            messagesPanel.revalidate();
            Rectangle bounds = bubble.getBounds();
            if (bounds.height <= 0) {
                return;
            }
            JViewport viewport = messagesScrollPane.getViewport();
            int viewHeight = viewport.getExtentSize().height;
            int panelHeight = messagesPanel.getHeight();
            if (viewHeight > 0 && panelHeight > viewHeight) {
                int maxY = Math.max(0, panelHeight - viewHeight);
                int targetY = Math.max(0, Math.min(maxY, bounds.y - Math.max(0, (viewHeight - bounds.height) / 2)));
                viewport.setViewPosition(new Point(0, targetY));
            } else {
                messagesPanel.scrollRectToVisible(bounds);
            }
        });
    }

    private void clearHighlights() {
        for (ChatMessageBubble b : bubbleList) {
            b.setHighlighted(false);
        }
    }

    private void resetSearchState() {
        clearHighlights();
        matchedBubbleIndices.clear();
        currentMatchPointer = -1;
        activeSearchKeyword = "";
        searchBar.resetStatus();
    }

    /**
     * Mở Dialog Trợ lý AI (LLM Assist - Mục U11h) kèm 5–10 tin nhắn gần nhất của cuộc chat hiện tại
     * (đã giải mã nếu là nhóm E2EE) và nội dung nháp trong {@link ChatInputArea}.
     */
    private void openLlmAssistDialog(String currentDraft) {
        Window parentWindow = SwingUtilities.getWindowAncestor(this);
        String draft = (currentDraft != null) ? currentDraft : inputArea.getInputText();

        ChatDataModels.Conversation conv = currentConversation;
        String conversationTitle = (conv != null && conv.getTitle() != null) ? conv.getTitle() : null;
        boolean isEncryptedGroup = conv != null && conv.isGroup() && conv.isEncrypted();
        long groupId = (conv != null && conv.isGroup()) ? conv.getGroupId() : -1L;
        long currentUserId = UserSession.getInstance().getCurrentUserId();
        PrivateKey privateKey = UserSession.getInstance().getPrivateKey();

        // Sao chép snapshot tin nhắn gần nhất ngay trên EDT để tránh sửa đổi đồng thời khi chạy SwingWorker
        List<ChatDataModels.ChatMessage> recentSnapshot = snapshotRecentMessages(conv, LLM_CONTEXT_MESSAGE_LIMIT * 2);

        LlmAssistDialog dialog = new LlmAssistDialog(
                parentWindow,
                conversationTitle,
                Collections.emptyList(),
                () -> buildRecentMessagesContextForLlm(groupId, isEncryptedGroup, currentUserId, privateKey, recentSnapshot),
                draft,
                text -> inputArea.setInputText(text)
        );
        dialog.setVisible(true);
    }

    private static List<ChatDataModels.ChatMessage> snapshotRecentMessages(
            ChatDataModels.Conversation conv, int maxCount) {
        if (conv == null || conv.getMessages() == null || conv.getMessages().isEmpty() || maxCount <= 0) {
            return Collections.emptyList();
        }
        List<ChatDataModels.ChatMessage> all = conv.getMessages();
        int start = Math.max(0, all.size() - maxCount);
        return new ArrayList<>(all.subList(start, all.size()));
    }

    /**
     * Chuẩn bị danh sách tối đa 10 tin nhắn gần nhất dạng văn bản rõ để gửi cho {@link common.LlmService}.
     * Chạy trên luồng nền {@link SwingWorker} — nếu là tin nhắn nhóm E2EE còn ở dạng ciphertext Base64,
     * tự động lấy khóa nhóm từ {@code group_keys} và giải mã bằng {@link CryptoUtil}.
     */
    List<String> buildRecentMessagesContextForLlm(long groupId,
                                                  boolean isEncryptedGroup,
                                                  long currentUserId,
                                                  PrivateKey privateKey,
                                                  List<ChatDataModels.ChatMessage> recentSnapshot) {
        if (recentSnapshot == null || recentSnapshot.isEmpty()) {
            return Collections.emptyList();
        }

        Map<Integer, SecretKey> groupKeyCache = new HashMap<>();
        Set<Integer> unavailableKeyVersions = new HashSet<>();
        List<String> context = new ArrayList<>();

        for (ChatDataModels.ChatMessage msg : recentSnapshot) {
            if (msg == null) {
                continue;
            }
            String plaintext = resolvePlaintextForLlm(
                    msg, groupId, isEncryptedGroup, currentUserId, privateKey,
                    groupKeyCache, unavailableKeyVersions);
            if (plaintext == null || plaintext.isBlank()) {
                continue;
            }

            String speaker;
            if (msg.isSelf()) {
                speaker = "Tôi";
            } else if (msg.getSenderName() != null && !msg.getSenderName().isBlank()) {
                speaker = msg.getSenderName().trim();
            } else {
                speaker = "Đối phương";
            }
            context.add(speaker + ": " + plaintext);
        }

        if (context.size() <= LLM_CONTEXT_MESSAGE_LIMIT) {
            return context;
        }
        return new ArrayList<>(context.subList(context.size() - LLM_CONTEXT_MESSAGE_LIMIT, context.size()));
    }

    private String resolvePlaintextForLlm(ChatDataModels.ChatMessage msg,
                                          long conversationGroupId,
                                          boolean isEncryptedGroup,
                                          long currentUserId,
                                          PrivateKey privateKey,
                                          Map<Integer, SecretKey> groupKeyCache,
                                          Set<Integer> unavailableKeyVersions) {
        String rawContent = msg.getContent();
        if (rawContent == null) {
            return null;
        }
        String trimmed = rawContent.trim();
        if (trimmed.isEmpty() || isUnreadablePlaceholder(trimmed)) {
            return null;
        }

        boolean encryptedMessage = msg.isEncrypted();
        if (!encryptedMessage && !isEncryptedGroup) {
            return trimmed;
        }

        // Nếu tin nhắn đã được giải mã sẵn sang văn bản rõ trong bộ nhớ -> dùng trực tiếp
        if (!encryptedMessage || msg.isDecrypted() || !isLikelyBase64Ciphertext(trimmed)) {
            return trimmed;
        }

        // Nếu vẫn đang là bản mã Base64 AES-GCM -> giải mã bằng khóa nhóm E2EE trước khi gửi LLM
        long effectiveGroupId = msg.getGroupId() > 0 ? msg.getGroupId() : conversationGroupId;
        String iv = msg.getIv();
        Integer keyVersion = msg.getKeyVersion();
        if (effectiveGroupId <= 0 || currentUserId <= 0 || privateKey == null
                || iv == null || iv.isBlank() || keyVersion == null || keyVersion < 1) {
            return null;
        }

        SecretKey groupKey = loadOrUnwrapGroupKey(
                effectiveGroupId, currentUserId, keyVersion, privateKey,
                groupKeyCache, unavailableKeyVersions);
        if (groupKey == null) {
            return null;
        }

        try {
            String decrypted = CryptoUtil.decryptMessage(trimmed, iv, groupKey);
            return (decrypted != null && !decrypted.isBlank()) ? decrypted.trim() : null;
        } catch (Exception ignored) {
            // Không gửi bản mã không giải mã được lên LLM
            return null;
        }
    }

    private SecretKey loadOrUnwrapGroupKey(long groupId,
                                           long currentUserId,
                                           int keyVersion,
                                           PrivateKey privateKey,
                                           Map<Integer, SecretKey> groupKeyCache,
                                           Set<Integer> unavailableKeyVersions) {
        if (groupKeyCache.containsKey(keyVersion)) {
            return groupKeyCache.get(keyVersion);
        }
        if (unavailableKeyVersions.contains(keyVersion)) {
            return null;
        }
        try {
            String wrappedKey = messageDAO.getEncryptedGroupKey(groupId, currentUserId, keyVersion);
            if (wrappedKey == null || wrappedKey.isBlank()) {
                unavailableKeyVersions.add(keyVersion);
                return null;
            }
            SecretKey unwrapped = CryptoUtil.unwrapGroupKey(wrappedKey, privateKey);
            groupKeyCache.put(keyVersion, unwrapped);
            return unwrapped;
        } catch (Exception ignored) {
            unavailableKeyVersions.add(keyVersion);
            return null;
        }
    }

    private static boolean isUnreadablePlaceholder(String text) {
        return "[Tin nhắn được mã hóa]".equals(text)
                || text.startsWith("[Không thể giải mã");
    }

    private static boolean isLikelyBase64Ciphertext(String text) {
        if (text == null) {
            return false;
        }
        String trimmed = text.trim();
        if (trimmed.length() < 24 || (trimmed.length() % 4) != 0) {
            return false;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            boolean valid = (c >= 'A' && c <= 'Z')
                    || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9')
                    || c == '+' || c == '/' || c == '=';
            if (!valid) {
                return false;
            }
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(trimmed);
            return decoded.length >= 16;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    /**
     * Gửi tin nhắn: lưu PostgreSQL qua {@link MessageDAO} rồi đẩy gói Socket realtime qua {@link ChatClient} (U11a–b).
     */
    public void sendMessage(String text) {
        if (currentConversation == null || text == null || text.trim().isEmpty()) {
            return;
        }

        final String trimmed = text.trim();
        final ChatDataModels.Conversation targetConv = currentConversation;
        final long currentUserId = UserSession.getInstance().getCurrentUserId();
        final String currentDisplayName = UserSession.getInstance().getCurrentFullName() != null
                ? UserSession.getInstance().getCurrentFullName()
                : "Bạn";

        boolean hasDbTarget = currentUserId > 0
                && ((targetConv.isGroup() && targetConv.getGroupId() > 0)
                || (!targetConv.isGroup() && targetConv.getPartnerId() > 0));

        if (!hasDbTarget) {
            // Dự phòng cho chế độ preview không đăng nhập (TestScreens)
            String timeNow = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"));
            ChatDataModels.ChatMessage newMsg = new ChatDataModels.ChatMessage(currentDisplayName, trimmed, timeNow, true);
            targetConv.getMessages().add(newMsg);
            targetConv.setLastMessage("Bạn: " + trimmed);
            targetConv.setLastMessageTime(timeNow);
            renderMessages(true);
            if (listener != null) {
                listener.onMessageSent(targetConv, trimmed);
            }
            return;
        }

        SwingWorker<ChatDataModels.ChatMessage, Void> worker = new SwingWorker<>() {
            @Override
            protected ChatDataModels.ChatMessage doInBackground() throws Exception {
                ChatDataModels.ChatMessage saved;
                ChatClient client = UserSession.getInstance().getChatClient();

                if (!targetConv.isGroup()) {
                    long partnerId = targetConv.getPartnerId();
                    saved = messageDAO.sendPrivateMessage(currentUserId, partnerId, currentDisplayName, trimmed);
                    if (client != null && client.isConnected()) {
                        String isoTs = saved.getSentAt() != null
                                ? saved.getSentAt().toInstant().toString()
                                : Instant.now().toString();
                        client.sendPrivateMessage(saved.getDbId(), partnerId, saved.getContent(), isoTs);
                    }
                } else {
                    long groupId = targetConv.getGroupId();
                    boolean groupEncrypted = groupDAO.isGroupEncrypted(groupId);
                    targetConv.setEncrypted(groupEncrypted);

                    if (groupEncrypted) {
                        PrivateKey privateKey = UserSession.getInstance().getPrivateKey();
                        GroupEncryptionService.EncryptedGroupMessage enc = GroupEncryptionService.getInstance()
                                .encryptGroupMessage(groupId, currentUserId, privateKey, trimmed);

                        // Lưu ciphertext Base64 + IV + key_version vào PostgreSQL (messages.content không lưu plaintext)
                        saved = messageDAO.sendGroupMessage(
                                currentUserId,
                                groupId,
                                currentDisplayName,
                                enc.getCiphertext(),
                                true,
                                enc.getIv(),
                                enc.getKeyVersion()
                        );
                        if (client != null && client.isConnected()) {
                            String isoTs = saved.getSentAt() != null
                                    ? saved.getSentAt().toInstant().toString()
                                    : Instant.now().toString();
                            client.sendGroupMessage(
                                    saved.getDbId(),
                                    groupId,
                                    targetConv.getTitle(),
                                    enc.getCiphertext(),
                                    true,
                                    enc.getIv(),
                                    enc.getKeyVersion(),
                                    isoTs
                            );
                        }
                        // Hiển thị văn bản rõ ngay tại Client người gửi sau khi đã lưu & gửi ciphertext
                        saved.setContent(trimmed);
                        saved.setDecrypted(true);
                    } else {
                        saved = messageDAO.sendGroupMessage(
                                currentUserId, groupId, currentDisplayName, trimmed, false, null, null);
                        if (client != null && client.isConnected()) {
                            String isoTs = saved.getSentAt() != null
                                    ? saved.getSentAt().toInstant().toString()
                                    : Instant.now().toString();
                            client.sendGroupMessage(
                                    saved.getDbId(), groupId, targetConv.getTitle(), saved.getContent(),
                                    false, null, null, isoTs);
                        }
                    }
                }
                return saved;
            }

            @Override
            protected void done() {
                try {
                    ChatDataModels.ChatMessage saved = get();
                    appendRealtimeMessage(targetConv, saved);
                    targetConv.setLastMessage("Bạn: " + saved.getContent());
                    targetConv.setLastMessageTime(MessageDAO.formatConversationTime(saved.getSentAt()));
                    targetConv.setLastActivityAt(saved.getSentAt());
                    if (currentConversation == targetConv) {
                        headerPanel.updateConversation(targetConv);
                    }

                    if (listener != null) {
                        listener.onMessageSent(targetConv, saved.getContent());
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    String detail = (cause != null && cause.getMessage() != null)
                            ? cause.getMessage() : ex.getMessage();
                    if (inputArea.getInputText().isEmpty()) {
                        inputArea.setInputText(trimmed);
                    }
                    JOptionPane.showMessageDialog(
                            ChatAreaPanel.this,
                            "Không thể gửi tin nhắn:\n" + detail,
                            "Lỗi gửi tin nhắn",
                            JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        };
        worker.execute();
    }

    private void handleClearHistory() {
        if (currentConversation == null) return;

        Object[] options = {"Xóa toàn bộ lịch sử (U11d)", "Chọn vài tin nhắn để xóa (U11e)", "Hủy"};
        int selected = JOptionPane.showOptionDialog(
                this,
                "Bạn muốn xóa lịch sử cuộc trò chuyện với \"" + currentConversation.getTitle() + "\" theo hình thức nào?",
                "Quản lý xóa lịch sử trò chuyện (U11d, U11e)",
                JOptionPane.DEFAULT_OPTION,
                JOptionPane.QUESTION_MESSAGE,
                null,
                options,
                options[0]
        );

        if (selected == 0) {
            int confirm = JOptionPane.showConfirmDialog(
                    this,
                    "Bạn có chắc chắn muốn XÓA TOÀN BỘ lịch sử chat với \"" + currentConversation.getTitle() + "\" ở phía bạn?\n"
                            + "Tin nhắn sẽ được ẩn khỏi lịch sử của bạn (đối phương vẫn giữ nguyên lịch sử).",
                    "Xác nhận xóa toàn bộ lịch sử",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE
            );
            if (confirm == JOptionPane.YES_OPTION) {
                clearConversationHistory(currentConversation);
            }
        } else if (selected == 1) {
            openDeleteMultipleMessagesDialog();
        }
    }

    /**
     * Xóa toàn bộ lịch sử trò chuyện ở phía người dùng hiện tại qua bảng {@code conversation_clears} (U11d).
     * Không xóa cứng bảng {@code messages}.
     */
    public void clearConversationHistory(ChatDataModels.Conversation targetConv) {
        if (targetConv == null) return;

        long currentUserId = UserSession.getInstance().getCurrentUserId();
        boolean hasDbTarget = currentUserId > 0
                && ((targetConv.isGroup() && targetConv.getGroupId() > 0)
                || (!targetConv.isGroup() && targetConv.getPartnerId() > 0));

        if (!hasDbTarget) {
            targetConv.getMessages().clear();
            targetConv.setLastMessage("(Đã xóa toàn bộ lịch sử trò chuyện)");
            targetConv.setLastMessageTime("");
            if (currentConversation == targetConv) {
                renderMessages(false);
            }
            if (listener != null) listener.onConversationUpdated(targetConv);
            JOptionPane.showMessageDialog(this, "Đã xóa toàn bộ lịch sử trò chuyện.", "Thông báo", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        SwingWorker<Void, Void> worker = new SwingWorker<>() {
            @Override
            protected Void doInBackground() throws Exception {
                if (targetConv.isGroup()) {
                    messageDAO.clearGroupConversation(currentUserId, targetConv.getGroupId());
                } else {
                    messageDAO.clearDirectConversation(currentUserId, targetConv.getPartnerId());
                }
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    targetConv.getMessages().clear();
                    targetConv.setLastMessage("(Đã xóa lịch sử trò chuyện)");
                    targetConv.setLastMessageTime("");
                    if (currentConversation == targetConv) {
                        resetSearchState();
                        renderMessages(false);
                    }
                    if (listener != null) {
                        listener.onConversationUpdated(targetConv);
                    }
                    JOptionPane.showMessageDialog(
                            ChatAreaPanel.this,
                            "Đã xóa toàn bộ lịch sử trò chuyện ở phía bạn.",
                            "Thông báo",
                            JOptionPane.INFORMATION_MESSAGE
                    );
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    JOptionPane.showMessageDialog(
                            ChatAreaPanel.this,
                            "Không thể xóa lịch sử trò chuyện:\n" + (cause != null ? cause.getMessage() : ex.getMessage()),
                            "Lỗi hệ thống",
                            JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        };
        worker.execute();
    }

    private void handleReportSpam() {
        if (currentConversation == null) return;
        if (listener != null) {
            listener.onSpamReported(currentConversation);
        }
    }

    /**
     * Cuộn đến và làm nổi bật tin nhắn theo {@code messages.id} trong DB (dùng cho Global Search U11g).
     */
    public void scrollToAndHighlightMessageById(long messageDbId) {
        scrollToAndHighlightMessageById(messageDbId, null);
    }

    /**
     * Cuộn đến và làm nổi bật tin nhắn theo {@code messages.id} kèm tô sáng từ khóa.
     */
    public void scrollToAndHighlightMessageById(long messageDbId, String keyword) {
        if (messageDbId <= 0) return;
        for (int i = 0; i < bubbleList.size(); i++) {
            ChatMessageBubble bubble = bubbleList.get(i);
            if (bubble.getMessage() != null && bubble.getMessage().getDbId() == messageDbId) {
                scrollToAndHighlightMessage(i, keyword);
                return;
            }
        }
    }

    /**
     * Cuộn đến và làm nổi bật một tin nhắn cụ thể theo chỉ số bong bóng.
     */
    public void scrollToAndHighlightMessage(int messageIndex) {
        scrollToAndHighlightMessage(messageIndex, null);
    }

    public void scrollToAndHighlightMessage(int messageIndex, String keyword) {
        if (messageIndex >= 0 && messageIndex < bubbleList.size()) {
            clearHighlights();
            ChatMessageBubble bubble = bubbleList.get(messageIndex);
            bubble.setSearchHighlight(true, keyword);
            scrollBubbleIntoCenter(bubble);
        }
    }

    private void syncConversationLastPreviewFromMessages(ChatDataModels.Conversation conv) {
        if (conv == null) return;
        List<ChatDataModels.ChatMessage> msgs = conv.getMessages();
        if (msgs.isEmpty()) {
            conv.setLastMessage("(Chưa có tin nhắn)");
            conv.setLastMessageTime("");
        } else {
            ChatDataModels.ChatMessage last = msgs.get(msgs.size() - 1);
            String prefix;
            if (last.isSelf()) {
                prefix = "Bạn: ";
            } else if (conv.isGroup() && last.getSenderName() != null && !last.getSenderName().isBlank()) {
                prefix = last.getSenderName() + ": ";
            } else {
                prefix = "";
            }
            conv.setLastMessage(prefix + (last.getContent() != null ? last.getContent() : ""));
            if (last.getSentAt() != null) {
                conv.setLastMessageTime(MessageDAO.formatConversationTime(last.getSentAt()));
                conv.setLastActivityAt(last.getSentAt());
            } else {
                conv.setLastMessageTime(last.getTimestamp() != null ? last.getTimestamp() : "");
            }
        }
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    public ChatDataModels.Conversation getCurrentConversation() {
        return currentConversation;
    }

    public ChatHeaderPanel getHeaderPanel() {
        return headerPanel;
    }

    public ChatSearchBar getSearchBar() {
        return searchBar;
    }

    public ChatInputArea getInputArea() {
        return inputArea;
    }

    /**
     * Panel danh sách tin nhắn tự khớp chiều rộng viewport và chỉ giãn chiều cao khi ít tin nhắn
     * để trạng thái trống căn giữa còn danh sách tin nhắn (có VerticalGlue ở cuối) xếp sát lên trên.
     */
    private static class ScrollableMessagesPanel extends JPanel implements Scrollable {
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(16, visibleRect.height - 16);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            Container parent = getParent();
            return parent instanceof JViewport && getPreferredSize().height < parent.getHeight();
        }
    }
}
