package user;

import user.dao.MessageDAO;
import user.service.ChatClient;
import user.service.UserSession;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.sql.Timestamp;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Tab 1: Danh sách các đoạn chat gần đây (ChatsTabPanel)
 * Nạp danh sách hội thoại 1-1 và nhóm thật từ PostgreSQL qua {@link MessageDAO},
 * hiển thị tin nhắn cuối, thời gian, huy hiệu tin chưa đọc và tự cập nhật realtime.
 */
public class ChatsTabPanel extends JPanel {

    private final UserSidebar sidebar;
    private final MessageDAO messageDAO = new MessageDAO();
    private final JPanel listContainer;
    private final List<ChatDataModels.Conversation> conversations = new ArrayList<>();
    private final List<ConversationItemPanel> itemPanels = new ArrayList<>();
    private final AtomicLong loadSequence = new AtomicLong(0);

    private String selectedConversationId = null;
    private String currentFilterQuery = "";

    public ChatsTabPanel(UserSidebar sidebar) {
        this.sidebar = sidebar;
        setLayout(new BorderLayout());
        setBackground(UserUITheme.COLOR_CARD_BACKGROUND);

        // Sub-header: Tiêu đề và Nút "+ Tạo nhóm"
        JPanel subHeader = new JPanel(new BorderLayout());
        subHeader.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
        subHeader.setBorder(new EmptyBorder(10, 14, 8, 14));

        JLabel lblTitle = new JLabel("Hội thoại gần đây");
        lblTitle.setFont(UserUITheme.FONT_BODY_BOLD);
        lblTitle.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
        subHeader.add(lblTitle, BorderLayout.WEST);

        JButton btnNewGroup = new JButton("+ Tạo nhóm");
        btnNewGroup.setFont(UserUITheme.FONT_SMALL_BOLD);
        btnNewGroup.setForeground(UserUITheme.COLOR_PRIMARY);
        btnNewGroup.setBackground(new Color(235, 243, 255));
        btnNewGroup.setFocusPainted(false);
        btnNewGroup.setBorderPainted(false);
        btnNewGroup.setCursor(new Cursor(Cursor.HAND_CURSOR));
        btnNewGroup.setBorder(new EmptyBorder(5, 10, 5, 10));
        btnNewGroup.addActionListener(e -> {
            if (sidebar != null) sidebar.notifyCreateGroupRequested();
        });
        subHeader.add(btnNewGroup, BorderLayout.EAST);

        add(subHeader, BorderLayout.NORTH);

        // Container danh sách cuộc trò chuyện
        listContainer = new JPanel();
        listContainer.setLayout(new BoxLayout(listContainer, BoxLayout.Y_AXIS));
        listContainer.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);

        renderEmptyMessage("Chưa có cuộc trò chuyện nào.");

        JScrollPane scrollPane = new JScrollPane(listContainer);
        scrollPane.setBorder(null);
        scrollPane.getVerticalScrollBar().setUnitIncrement(14);
        scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        add(scrollPane, BorderLayout.CENTER);
    }

    /**
     * Tải lại toàn bộ danh sách hội thoại 1-1 và nhóm chat thật từ PostgreSQL trên {@link SwingWorker}.
     */
    public void reloadFromDatabase() {
        reloadFromDatabase(true);
    }

    /**
     * Tải lại danh sách hội thoại từ PostgreSQL.
     *
     * @param notifySelectionIfChanged {@code true} để tự chọn hội thoại đầu tiên nếu chưa có hội thoại nào đang mở.
     */
    public void reloadFromDatabase(boolean notifySelectionIfChanged) {
        long currentUserId = UserSession.getInstance().getCurrentUserId();
        if (currentUserId <= 0) {
            conversations.clear();
            selectedConversationId = null;
            renderEmptyMessage("Chưa có cuộc trò chuyện nào.");
            return;
        }

        final long seq = loadSequence.incrementAndGet();
        final Set<Long> onlineSnapshot = getRealtimeOnlineUserIds();
        if (conversations.isEmpty()) {
            renderEmptyMessage("Đang tải danh sách hội thoại...");
        }

        SwingWorker<List<ChatDataModels.Conversation>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<ChatDataModels.Conversation> doInBackground() throws Exception {
                return messageDAO.getUserConversations(currentUserId, onlineSnapshot);
            }

            @Override
            protected void done() {
                if (seq != loadSequence.get()) {
                    return;
                }
                try {
                    List<ChatDataModels.Conversation> loaded = get();
                    Set<Long> latestOnline = getRealtimeOnlineUserIds();

                    // Giữ lại unreadCount và danh sách tin nhắn đã nạp (nếu có) từ bộ nhớ hiện tại
                    Map<String, ChatDataModels.Conversation> previousById = new HashMap<>();
                    for (ChatDataModels.Conversation prev : conversations) {
                        previousById.put(prev.getId(), prev);
                    }

                    for (ChatDataModels.Conversation c : loaded) {
                        applyOnlineToConversation(c, latestOnline);
                        ChatDataModels.Conversation prev = previousById.get(c.getId());
                        if (prev != null) {
                            if (!c.getId().equals(selectedConversationId)) {
                                c.setUnreadCount(prev.getUnreadCount());
                            }
                            if (prev.isMessagesLoaded() && !prev.getMessages().isEmpty()) {
                                c.setMessages(prev.getMessages());
                                c.setMessagesLoaded(true);
                            }
                        }
                    }

                    // Nếu đang mở một hội thoại mới (chưa gửi tin nhắn nào) thì giữ lại trong danh sách
                    ChatDataModels.Conversation prevSelected = (selectedConversationId != null)
                            ? previousById.get(selectedConversationId) : null;
                    if (prevSelected != null) {
                        boolean foundInLoaded = false;
                        for (ChatDataModels.Conversation c : loaded) {
                            if (c.getId().equals(prevSelected.getId())) {
                                foundInLoaded = true;
                                break;
                            }
                        }
                        if (!foundInLoaded) {
                            applyOnlineToConversation(prevSelected, latestOnline);
                            loaded.add(0, prevSelected);
                        }
                    }

                    conversations.clear();
                    conversations.addAll(loaded);

                    String prevSelectionId = selectedConversationId;
                    ChatDataModels.Conversation selectedConv = getConversation(selectedConversationId);
                    if (selectedConv == null && !conversations.isEmpty()) {
                        selectedConv = conversations.get(0);
                        selectedConversationId = selectedConv.getId();
                    } else if (conversations.isEmpty()) {
                        selectedConversationId = null;
                    }

                    renderList();

                    if (notifySelectionIfChanged && sidebar != null) {
                        if (selectedConv != null && !selectedConv.getId().equals(prevSelectionId)) {
                            sidebar.notifyConversationSelected(selectedConv);
                        } else if (selectedConv == null && prevSelectionId != null) {
                            sidebar.notifyConversationSelected(null);
                        }
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    String detail = (cause != null && cause.getMessage() != null)
                            ? cause.getMessage()
                            : "Không thể tải danh sách hội thoại từ cơ sở dữ liệu.";
                    renderEmptyMessage("Lỗi tải hội thoại: " + detail);
                }
            }
        };
        worker.execute();
    }

    private void applyOnlineToConversation(ChatDataModels.Conversation c, Set<Long> onlineSet) {
        if (c == null) return;
        if (!c.isGroup()) {
            if (c.getPartnerId() > 0) {
                c.setOnline(onlineSet.contains(c.getPartnerId()));
            }
        } else {
            for (ChatDataModels.GroupMember gm : c.getGroupMembers()) {
                if (gm.getUserId() > 0) {
                    gm.setOnline(onlineSet.contains(gm.getUserId()));
                }
            }
        }
    }

    private Set<Long> getRealtimeOnlineUserIds() {
        ChatClient client = UserSession.getInstance().getChatClient();
        if (client != null && client.isConnected()) {
            return client.getOnlineUserIds();
        }
        return Collections.emptySet();
    }

    private void renderEmptyMessage(String text) {
        listContainer.removeAll();
        itemPanels.clear();

        JPanel emptyBox = new JPanel(new GridBagLayout());
        emptyBox.setOpaque(false);
        emptyBox.setBorder(new EmptyBorder(32, 16, 32, 16));

        JLabel lbl = new JLabel("<html><div style='text-align:center; width:240px;'>"
                + escapeHtml(text) + "</div></html>");
        lbl.setFont(UserUITheme.FONT_SMALL);
        lbl.setForeground(UserUITheme.COLOR_TEXT_MUTED);
        emptyBox.add(lbl);

        listContainer.add(emptyBox);
        listContainer.revalidate();
        listContainer.repaint();
    }

    private void renderList() {
        listContainer.removeAll();
        itemPanels.clear();

        if (conversations.isEmpty()) {
            renderEmptyMessage("Chưa có cuộc trò chuyện nào. Hãy chọn một người bạn ở tab Bạn bè hoặc Tìm kiếm để bắt đầu!");
            return;
        }

        String normQuery = normalizeVietnamese(currentFilterQuery);
        int visibleCount = 0;

        for (ChatDataModels.Conversation c : conversations) {
            ConversationItemPanel item = new ConversationItemPanel(c);
            itemPanels.add(item);

            if (normQuery.isEmpty() || matchesConversation(c, normQuery)) {
                listContainer.add(item);
                visibleCount++;
            }
        }

        if (visibleCount == 0) {
            JPanel emptyBox = new JPanel(new GridBagLayout());
            emptyBox.setOpaque(false);
            emptyBox.setBorder(new EmptyBorder(24, 16, 24, 16));
            JLabel lbl = new JLabel("Không tìm thấy hội thoại phù hợp.");
            lbl.setFont(UserUITheme.FONT_SMALL);
            lbl.setForeground(UserUITheme.COLOR_TEXT_MUTED);
            emptyBox.add(lbl);
            listContainer.add(emptyBox);
        }

        listContainer.revalidate();
        listContainer.repaint();
    }

    private static boolean matchesConversation(ChatDataModels.Conversation c, String normQuery) {
        if (normalizeVietnamese(c.getTitle()).contains(normQuery)) return true;
        if (normalizeVietnamese(c.getSubtitle()).contains(normQuery)) return true;
        if (normalizeVietnamese(c.getPartnerUsername()).contains(normQuery)) return true;
        if (normalizeVietnamese(c.getLastMessage()).contains(normQuery)) return true;
        return false;
    }

    public void filter(String query) {
        this.currentFilterQuery = (query != null) ? query.trim() : "";
        renderList();
    }

    public void selectConversation(String id) {
        selectedConversationId = id;
        boolean unreadCleared = false;
        for (ChatDataModels.Conversation c : conversations) {
            if (c.getId().equals(id) && c.getUnreadCount() > 0) {
                c.setUnreadCount(0);
                unreadCleared = true;
            }
        }
        if (unreadCleared) {
            renderList();
            return;
        }
        for (ConversationItemPanel item : itemPanels) {
            item.setSelected(item.conversation.getId().equals(id));
        }
    }

    public void addConversation(ChatDataModels.Conversation newConv) {
        if (newConv == null) return;
        ChatDataModels.Conversation existing = findMatchingConversation(newConv);
        if (existing != null) {
            conversations.remove(existing);
            conversations.add(0, existing);
            renderList();
            selectConversation(existing.getId());
            return;
        }
        conversations.add(0, newConv);
        renderList();
        selectConversation(newConv.getId());
    }

    /**
     * Đưa hội thoại lên đầu danh sách (hoặc thêm mới nếu chưa có) mà không tự ý đổi hội thoại đang mở
     * khi {@code selectIt == false}.
     */
    public ChatDataModels.Conversation upsertConversationAtTop(ChatDataModels.Conversation conv, boolean selectIt) {
        if (conv == null) return null;
        ChatDataModels.Conversation existing = findMatchingConversation(conv);
        ChatDataModels.Conversation target;
        if (existing != null) {
            if (conv.getTitle() != null && !conv.getTitle().isBlank()) {
                existing.setTitle(conv.getTitle());
            }
            if (conv.getEmail() != null && !conv.getEmail().isBlank()) {
                existing.setEmail(conv.getEmail());
            }
            if (conv.getAddress() != null && !conv.getAddress().isBlank()) {
                existing.setAddress(conv.getAddress());
            }
            if (conv.getLastMessage() != null && !conv.getLastMessage().isBlank()) {
                existing.setLastMessage(conv.getLastMessage());
            }
            if (conv.getLastMessageTime() != null && !conv.getLastMessageTime().isBlank()) {
                existing.setLastMessageTime(conv.getLastMessageTime());
            }
            if (conv.getLastActivityAt() != null) {
                existing.setLastActivityAt(conv.getLastActivityAt());
            }
            conversations.remove(existing);
            conversations.add(0, existing);
            target = existing;
        } else {
            conversations.add(0, conv);
            target = conv;
        }

        if (selectIt) {
            selectedConversationId = target.getId();
            target.setUnreadCount(0);
        }
        renderList();
        return target;
    }

    /**
     * Cập nhật tin nhắn cuối của hội thoại và đưa lên đầu danh sách (giữ nguyên hội thoại đang chọn).
     */
    public void updateLastMessage(String convId, String message, String time) {
        updateConversationPreview(convId, message, time, false, true);
    }

    /**
     * Cập nhật tin nhắn cuối của hội thoại; tùy chọn tăng số chưa đọc và đẩy lên đầu danh sách.
     */
    public void updateConversationPreview(String convId, String message, String time,
                                          boolean incrementUnread, boolean moveToTop) {
        ChatDataModels.Conversation target = getConversation(convId);
        if (target == null) {
            return;
        }
        target.setLastMessage(message != null ? message : "");
        target.setLastMessageTime(time != null ? time : "");
        if (moveToTop) {
            target.setLastActivityAt(Timestamp.from(Instant.now()));
            conversations.remove(target);
            conversations.add(0, target);
        }
        if (incrementUnread && !target.getId().equals(selectedConversationId)) {
            target.setUnreadCount(target.getUnreadCount() + 1);
        } else if (target.getId().equals(selectedConversationId)) {
            target.setUnreadCount(0);
        }
        renderList();
    }

    public ChatDataModels.Conversation findDirectConversation(long partnerId, String username) {
        if (partnerId > 0) {
            ChatDataModels.Conversation byKey = getConversation(ChatDataModels.Conversation.directKey(partnerId));
            if (byKey != null) return byKey;
            for (ChatDataModels.Conversation c : conversations) {
                if (!c.isGroup() && c.getPartnerId() == partnerId) {
                    return c;
                }
            }
        }
        if (username != null && !username.isBlank()) {
            String clean = username.trim().replaceFirst("^@", "");
            for (ChatDataModels.Conversation c : conversations) {
                if (c.isGroup()) continue;
                if (clean.equalsIgnoreCase(c.getPartnerUsername())
                        || ("@" + clean).equalsIgnoreCase(c.getSubtitle())) {
                    return c;
                }
            }
        }
        return null;
    }

    public ChatDataModels.Conversation findGroupConversation(long groupId) {
        if (groupId <= 0) return null;
        ChatDataModels.Conversation byKey = getConversation(ChatDataModels.Conversation.groupKey(groupId));
        if (byKey != null) return byKey;
        for (ChatDataModels.Conversation c : conversations) {
            if (c.isGroup() && c.getGroupId() == groupId) {
                return c;
            }
        }
        return null;
    }

    public ChatDataModels.Conversation findMatchingConversation(ChatDataModels.Conversation candidate) {
        if (candidate == null) return null;
        if (candidate.isGroup() && candidate.getGroupId() > 0) {
            ChatDataModels.Conversation g = findGroupConversation(candidate.getGroupId());
            if (g != null) return g;
        }
        if (!candidate.isGroup() && (candidate.getPartnerId() > 0 || candidate.getPartnerUsername() != null)) {
            ChatDataModels.Conversation d = findDirectConversation(candidate.getPartnerId(), candidate.getPartnerUsername());
            if (d != null) return d;
        }
        return getConversation(candidate.getId());
    }

    public ChatDataModels.Conversation getConversation(String id) {
        if (id == null) return null;
        for (ChatDataModels.Conversation c : conversations) {
            if (id.equals(c.getId())) return c;
        }
        return null;
    }

    public ChatDataModels.Conversation getSelectedConversation() {
        return getConversation(selectedConversationId);
    }

    public List<ChatDataModels.Conversation> getAllConversations() {
        return conversations;
    }

    public void refreshConversationList() {
        renderList();
    }

    /**
     * Xóa một hội thoại khỏi danh sách hiển thị (khi người dùng rời nhóm hoặc bị xóa khỏi nhóm).
     *
     * @return hội thoại đang được chọn mới (nếu còn), hoặc {@code null} nếu danh sách trống.
     */
    public ChatDataModels.Conversation removeConversationById(String convId) {
        if (convId == null) {
            return getSelectedConversation();
        }
        conversations.removeIf(c -> convId.equals(c.getId()));
        if (convId.equals(selectedConversationId)) {
            selectedConversationId = conversations.isEmpty() ? null : conversations.get(0).getId();
        }
        renderList();
        return getSelectedConversation();
    }

    private static String normalizeVietnamese(String text) {
        if (text == null || text.isEmpty()) return "";
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd')
                .replace('Đ', 'D');
        return normalized.toLowerCase(Locale.ROOT).trim();
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /**
     * Từng dòng mục cuộc trò chuyện được tinh chỉnh hiện đại, gọn gàng, nền xanh nhạt khi chọn
     */
    private class ConversationItemPanel extends JPanel {
        private final ChatDataModels.Conversation conversation;
        private boolean isHover = false;
        private boolean isSelected = false;

        public ConversationItemPanel(ChatDataModels.Conversation conv) {
            this.conversation = conv;
            this.isSelected = conv.getId().equals(selectedConversationId);

            setLayout(new BorderLayout(12, 0));
            setOpaque(true);
            setCursor(new Cursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(300, 58));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 58));

            updateAppearance();

            // Left: Avatar nhỏ gọn, tinh tế 40px
            AvatarComponent avt = new AvatarComponent(
                    conv.getTitle(), 40, conv.getAvatarColor(), conv.isGroup(),
                    conv.isGroup() ? null : conv.isOnline()
            );
            add(avt, BorderLayout.WEST);

            // Center: Tiêu đề và nội dung tin nhắn giới hạn 1 dòng kèm dấu ...
            JPanel centerBox = new JPanel(new GridLayout(2, 1, 0, 2));
            centerBox.setOpaque(false);

            JLabel lblName = new JLabel(conv.getTitle());
            lblName.setFont(conv.getUnreadCount() > 0 ? UserUITheme.FONT_BODY_BOLD : UserUITheme.FONT_BODY);
            lblName.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);

            String rawMsg = conv.getLastMessage() != null ? conv.getLastMessage() : "";
            String singleLineMsg = rawMsg.replace('\r', ' ').replace('\n', ' ').trim();
            String previewMsg = singleLineMsg;
            if (previewMsg.length() > 34) {
                previewMsg = previewMsg.substring(0, 31) + "...";
            }
            JLabel lblMsg = new JLabel(previewMsg);
            lblMsg.setFont(UserUITheme.FONT_SMALL);
            lblMsg.setForeground(conv.getUnreadCount() > 0 ? UserUITheme.COLOR_TEXT_PRIMARY : UserUITheme.COLOR_TEXT_SECONDARY);
            lblMsg.setToolTipText(rawMsg);

            centerBox.add(lblName);
            centerBox.add(lblMsg);
            add(centerBox, BorderLayout.CENTER);

            // Right: Thời gian gửi tin nhắn gần nhất và Huy hiệu tin chưa đọc
            JPanel rightBox = new JPanel();
            rightBox.setLayout(new BoxLayout(rightBox, BoxLayout.Y_AXIS));
            rightBox.setOpaque(false);

            String timeText = conv.getLastMessageTime() != null ? conv.getLastMessageTime() : "";
            JLabel lblTime = new JLabel(timeText);
            lblTime.setFont(UserUITheme.FONT_TIMESTAMP);
            lblTime.setForeground(conv.getUnreadCount() > 0 ? UserUITheme.COLOR_PRIMARY : UserUITheme.COLOR_TEXT_MUTED);
            lblTime.setAlignmentX(Component.RIGHT_ALIGNMENT);
            rightBox.add(lblTime);

            if (conv.getUnreadCount() > 0) {
                rightBox.add(Box.createVerticalStrut(3));
                String badgeStr = conv.getUnreadCount() > 99 ? "99+" : String.valueOf(conv.getUnreadCount());
                JLabel lblBadge = new JLabel(badgeStr) {
                    @Override
                    protected void paintComponent(Graphics g) {
                        Graphics2D g2 = (Graphics2D) g.create();
                        UserUITheme.enableAntialiasing(g2);
                        g2.setColor(UserUITheme.COLOR_PRIMARY);
                        g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
                        g2.dispose();
                        super.paintComponent(g);
                    }
                };
                lblBadge.setFont(new Font(UserUITheme.FONT_FAMILY, Font.BOLD, 10));
                lblBadge.setForeground(Color.WHITE);
                lblBadge.setHorizontalAlignment(SwingConstants.CENTER);
                int badgeW = badgeStr.length() > 2 ? 26 : 18;
                lblBadge.setPreferredSize(new Dimension(badgeW, 18));
                lblBadge.setMaximumSize(new Dimension(badgeW, 18));
                lblBadge.setAlignmentX(Component.RIGHT_ALIGNMENT);
                rightBox.add(lblBadge);
            }

            add(rightBox, BorderLayout.EAST);

            // Sự kiện hover và click chuột
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    isHover = true;
                    updateAppearance();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    isHover = false;
                    updateAppearance();
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    selectConversation(conv.getId());
                    if (sidebar != null) {
                        sidebar.notifyConversationSelected(conv);
                    }
                }
            });
        }

        private void updateAppearance() {
            if (isSelected) {
                setBackground(new Color(239, 246, 255));
                setBorder(new CompoundBorder(
                        BorderFactory.createMatteBorder(0, 3, 1, 0, UserUITheme.COLOR_PRIMARY),
                        new EmptyBorder(8, 11, 8, 14)
                ));
            } else if (isHover) {
                setBackground(new Color(248, 250, 252));
                setBorder(new CompoundBorder(
                        BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(243, 244, 246)),
                        new EmptyBorder(8, 14, 8, 14)
                ));
            } else {
                setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
                setBorder(new CompoundBorder(
                        BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(243, 244, 246)),
                        new EmptyBorder(8, 14, 8, 14)
                ));
            }
            repaint();
        }

        public void setSelected(boolean sel) {
            this.isSelected = sel;
            updateAppearance();
        }
    }
}
