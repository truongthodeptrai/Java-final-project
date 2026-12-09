package user;

import server.SocketProtocol;
import user.dao.MessageDAO;
import user.dao.SocialDAO;
import user.dao.UserAuthDAO;
import user.service.ChatClient;
import user.service.UserSession;

import javax.swing.*;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.sql.Timestamp;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;

/**
 * Khung ứng dụng chính dành cho Người dùng (UserMainFrame)
 * Bố cục 3 cột hiện đại kết hợp BorderLayout và JSplitPane:
 * - Cột 1 (Sidebar trái): Header người dùng (Avatar, Tên, Online, Bánh răng), Thanh tìm kiếm nhanh, Thanh 5 Tab chuyển đổi.
 * - Cột 2 (Giữa): Khung trò chuyện chính (ChatAreaPanel) với lịch sử tin nhắn, gợi ý AI LLM, thanh nhập liệu.
 * - Cột 3 (Phải): Thông tin chi tiết cá nhân / nhóm, danh sách thành viên, mã hóa và tùy chọn bảo mật (ChatDetailsPanel).
 */
public class UserMainFrame extends JFrame {

    private final String currentUsername;
    private String currentDisplayName;
    private final SocialDAO socialDAO = new SocialDAO();
    private final MessageDAO messageDAO = new MessageDAO();
    private ChatClient.ChatEventListener sessionEventListener;

    // 3 Cột chính
    private UserSidebar sidebar;
    private ChatAreaPanel chatArea;
    private ChatDetailsPanel chatDetails;

    // SplitPanes điều khiển co giãn
    private JSplitPane mainSplit;
    private JSplitPane rightSplit;
    private boolean isDetailsVisible = true;

    public UserMainFrame() {
        this(
                UserSession.getInstance().getCurrentUsername(),
                UserSession.getInstance().getCurrentFullName()
        );
    }

    public UserMainFrame(String username) {
        this(
                username,
                resolveDisplayNameForUsername(username)
        );
    }

    public UserMainFrame(String username, String displayName) {
        super("ChatConnect - Ứng dụng Trò chuyện Trực tuyến");
        UserAuthDAO.UserRecord sessionUser = UserSession.getInstance().getCurrentUser();
        String fallbackUser = (sessionUser != null && sessionUser.getUsername() != null)
                ? sessionUser.getUsername()
                : "user";
        String fallbackName = (sessionUser != null && sessionUser.getFullName() != null)
                ? sessionUser.getFullName()
                : fallbackUser;

        this.currentUsername = (username != null && !username.trim().isEmpty()) ? username.trim() : fallbackUser;
        this.currentDisplayName = (displayName != null && !displayName.trim().isEmpty()) ? displayName.trim() : fallbackName;
        setTitle("ChatConnect - " + this.currentDisplayName + " (@" + this.currentUsername + ")");

        initComponents();
        attachSessionListeners();
    }

    private static String resolveDisplayNameForUsername(String username) {
        UserAuthDAO.UserRecord sessionUser = UserSession.getInstance().getCurrentUser();
        if (sessionUser != null && sessionUser.getFullName() != null
                && (username == null || username.equalsIgnoreCase(sessionUser.getUsername()))) {
            return sessionUser.getFullName();
        }
        return (username != null && !username.trim().isEmpty()) ? username.trim() : "Người dùng";
    }

    private void initComponents() {
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1280, 800);
        setMinimumSize(new Dimension(1000, 650));
        setLocationRelativeTo(null);
        setLayout(new BorderLayout());

        // Áp dụng theme và font chuẩn Segoe UI / Arial
        UserUITheme.applyGlobalTheme();
        getContentPane().setBackground(UserUITheme.COLOR_BACKGROUND);

        // =====================================================================
        // 1. KHỞI TẠO CỘT 1: SIDEBAR TRÁI (UserSidebar)
        // =====================================================================
        sidebar = new UserSidebar(currentUsername, currentDisplayName, new UserSidebar.SidebarListener() {
            @Override
            public void onConversationSelected(ChatDataModels.Conversation conv) {
                chatArea.setConversation(conv);
                chatDetails.setConversation(conv);
            }

            @Override
            public void onOpenProfile() {
                openProfileDialog();
            }

            @Override
            public void onChangePassword() {
                openChangePasswordDialog();
            }

            @Override
            public void onLogout() {
                handleLogout();
            }

            @Override
            public void onCreateGroupRequested() {
                openCreateGroupDialog();
            }

            @Override
            public void onCreateGroupWithUserRequested(String username, String fullName) {
                openCreateGroupDialog(username, fullName);
            }

            @Override
            public void onGlobalSearchRequested() {
                openGlobalSearchDialog();
            }
        });

        // =====================================================================
        // 2. KHỞI TẠO CỘT 2: KHUNG CHAT CHÍNH (ChatAreaPanel)
        // =====================================================================
        chatArea = new ChatAreaPanel(new ChatAreaPanel.ChatAreaListener() {
            @Override
            public void onMessageSent(ChatDataModels.Conversation conversation, String message) {
                String timeLabel = (conversation.getLastMessageTime() != null && !conversation.getLastMessageTime().isBlank())
                        ? conversation.getLastMessageTime() : "Vừa xong";
                sidebar.getChatsPanel().updateLastMessage(conversation.getId(), "Bạn: " + message, timeLabel);
                if (chatArea.getCurrentConversation() == conversation) {
                    chatDetails.setConversation(conversation);
                }
            }

            @Override
            public void onToggleDetails() {
                toggleDetailsColumn();
            }

            @Override
            public void onSpamReported(ChatDataModels.Conversation conversation) {
                openSpamReportDialog(conversation);
            }

            @Override
            public void onConversationUpdated(ChatDataModels.Conversation conversation) {
                sidebar.getChatsPanel().refreshConversationList();
                if (chatArea.getCurrentConversation() == conversation) {
                    chatDetails.setConversation(conversation);
                }
            }
        });

        // =====================================================================
        // 3. KHỞI TẠO CỘT 3: THÔNG TIN CHI TIẾT (ChatDetailsPanel)
        // =====================================================================
        chatDetails = new ChatDetailsPanel(new ChatDetailsPanel.DetailsListener() {
            @Override
            public void onCloseDetails() {
                toggleDetailsColumn();
            }

            @Override
            public void onManageGroup(ChatDataModels.Conversation conversation) {
                openGroupManagementDialog(conversation);
            }

            @Override
            public void onBlockUser(String targetName) {
                handleBlockFromDetails(targetName);
            }

            @Override
            public void onReportSpam(ChatDataModels.Conversation conversation) {
                openSpamReportDialog(conversation);
            }

            @Override
            public void onClearHistory(ChatDataModels.Conversation conversation) {
                chatArea.clearConversationHistory(conversation);
            }
        });

        // =====================================================================
        // 4. KẾT HỢP BỐ CỤC 3 CỘT BẰNG JSPLITPANE TINH TẾ
        // =====================================================================
        // SplitPane phụ bên phải: Cột 2 (ChatArea) + Cột 3 (ChatDetails)
        rightSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, chatArea, chatDetails);
        setupSplitPane(rightSplit);
        rightSplit.setResizeWeight(1.0); // Khung chat tự động co giãn, Cột chi tiết giữ kích thước chuẩn 320px

        // SplitPane chính: Cột 1 (Sidebar) + SplitPane phụ
        mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sidebar, rightSplit);
        setupSplitPane(mainSplit);
        mainSplit.setResizeWeight(0.0); // Sidebar giữ độ rộng cố định khi phóng to màn hình

        add(mainSplit, BorderLayout.CENTER);

        // Đăng ký phím tắt toàn cục: Ctrl+F (tìm trong chat hiện tại), Ctrl+Shift+F & Ctrl+K (tìm toàn cục)
        KeyStroke ctrlF = KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F, java.awt.event.InputEvent.CTRL_DOWN_MASK);
        getRootPane().registerKeyboardAction(e -> chatArea.openSearchBar(), ctrlF, JComponent.WHEN_IN_FOCUSED_WINDOW);

        KeyStroke ctrlShiftF = KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F, java.awt.event.InputEvent.CTRL_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK);
        getRootPane().registerKeyboardAction(e -> openGlobalSearchDialog(), ctrlShiftF, JComponent.WHEN_IN_FOCUSED_WINDOW);

        KeyStroke ctrlK = KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_K, java.awt.event.InputEvent.CTRL_DOWN_MASK);
        getRootPane().registerKeyboardAction(e -> openGlobalSearchDialog(), ctrlK, JComponent.WHEN_IN_FOCUSED_WINDOW);

        // Lắng nghe thay đổi kích thước cửa sổ để giữ đúng tỷ lệ các cột
        addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentShown(java.awt.event.ComponentEvent e) {
                applyDividers();
            }

            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                applyDividers();
            }
        });

        // Nạp cuộc trò chuyện đầu tiên mặc định & dữ liệu xã hội thật từ PostgreSQL
        SwingUtilities.invokeLater(() -> {
            applyDividers();

            ChatDataModels.Conversation defaultConv = sidebar.getChatsPanel().getSelectedConversation();
            if (defaultConv != null) {
                chatArea.setConversation(defaultConv);
                chatDetails.setConversation(defaultConv);
            }

            if (UserSession.getInstance().isLoggedIn()) {
                sidebar.loadInitialSocialData();
                ChatClient client = UserSession.getInstance().getChatClient();
                if (client != null && client.isConnected()) {
                    Set<Long> cachedOnline = client.getOnlineUserIds();
                    if (!cachedOnline.isEmpty()) {
                        syncOnlineUsersAcrossUI(cachedOnline);
                    }
                    // Yêu cầu server gửi lại danh sách online mới nhất trên luồng nền
                    new Thread(client::requestOnlineList, "ChatClient-RequestOnlineList").start();
                }
            }
        });
    }

    private void applyDividers() {
        mainSplit.setDividerLocation(340);
        if (isDetailsVisible) {
            int rightWidth = rightSplit.getWidth();
            if (rightWidth >= 650) {
                rightSplit.setDividerLocation(rightWidth - 320);
            } else if (rightWidth > 0) {
                rightSplit.setDividerLocation((int)(rightWidth * 0.65));
            }
        }
    }

    /**
     * Tinh chỉnh thanh trượt JSplitPane hiện đại, phẳng và mảnh
     */
    private void setupSplitPane(JSplitPane splitPane) {
        splitPane.setBorder(null);
        splitPane.setDividerSize(4);
        splitPane.setContinuousLayout(true);
        splitPane.setOpaque(false);

        splitPane.setUI(new BasicSplitPaneUI() {
            @Override
            public BasicSplitPaneDivider createDefaultDivider() {
                return new BasicSplitPaneDivider(this) {
                    @Override
                    public void paint(Graphics g) {
                        g.setColor(UserUITheme.COLOR_BORDER);
                        g.fillRect(0, 0, getWidth(), getHeight());
                    }
                };
            }
        });
    }

    /**
     * Ẩn / Hiện Cột 3 bên phải
     */
    private void toggleDetailsColumn() {
        isDetailsVisible = !isDetailsVisible;
        chatDetails.setVisible(isDetailsVisible);
        if (isDetailsVisible) {
            rightSplit.setDividerLocation(rightSplit.getWidth() - 320);
            rightSplit.setDividerSize(4);
        } else {
            rightSplit.setDividerSize(0);
        }
        rightSplit.revalidate();
        rightSplit.repaint();
    }

    /**
     * Mở ProfileDialog (U2: tải và cập nhật thông tin thật từ PostgreSQL)
     */
    public void openProfileDialog() {
        ProfileDialog dialog = new ProfileDialog(this);
        dialog.setVisible(true);

        if (dialog.isSaved()) {
            this.currentDisplayName = dialog.getUpdatedFullName();
            sidebar.updateDisplayName(this.currentDisplayName);
            setTitle("ChatConnect - " + this.currentDisplayName + " (@" + this.currentUsername + ")");
        }
    }

    /**
     * Mở ChangePasswordDialog (U4: đổi mật khẩu & mã hóa lại Private Key E2EE)
     */
    public void openChangePasswordDialog() {
        ChangePasswordDialog dialog = new ChangePasswordDialog(this, currentUsername);
        dialog.setVisible(true);
    }

    /**
     * Mở CreateGroupDialog (Tạo nhóm chat mới)
     */
    public void openCreateGroupDialog() {
        openCreateGroupDialog(null, null);
    }

    /**
     * Mở CreateGroupDialog và chọn sẵn 1 người dùng cụ thể (từ OnlineTabPanel / SearchTabPanel — U8, U9)
     */
    public void openCreateGroupDialog(String preselectedUsername, String preselectedFullName) {
        List<String> friends = sidebar.getFriendsPanel().getFriendDisplayList();
        CreateGroupDialog dialog = new CreateGroupDialog(
                this,
                friends,
                preselectedUsername,
                preselectedFullName,
                (groupName, members, encrypted) -> {
                    String newId = "chat_group_" + System.currentTimeMillis();
                    ChatDataModels.Conversation newGroup = new ChatDataModels.Conversation(
                            newId, groupName, members.size() + 1 + " thành viên",
                            "Bạn đã tạo nhóm mới", "Vừa xong", 0, true, true, encrypted
                    );
                    // Người tạo nhóm là Admin mặc định
                    newGroup.addGroupMember(new ChatDataModels.GroupMember(currentUsername, currentDisplayName, true));
                    for (String m : members) {
                        String cleanName = m.replaceAll("\\(.*?\\)", "").trim();
                        String userTag = extractUsernameTag(m, cleanName);
                        newGroup.addGroupMember(new ChatDataModels.GroupMember(userTag, cleanName, false));
                    }
                    newGroup.getMessages().add(new ChatDataModels.ChatMessage(
                            "Hệ thống", "Nhóm \"" + groupName + "\" đã được tạo thành công." + (encrypted ? " Cuộc trò chuyện được mã hóa đầu cuối." : ""),
                            "Vừa xong", false
                    ));

                    sidebar.getChatsPanel().addConversation(newGroup);
                    chatArea.setConversation(newGroup);
                    chatDetails.setConversation(newGroup);
                }
        );
        dialog.setVisible(true);
    }

    private static String extractUsernameTag(String displayEntry, String fallbackName) {
        if (displayEntry != null) {
            int start = displayEntry.indexOf("(@");
            int end = displayEntry.indexOf(')', start);
            if (start >= 0 && end > start + 2) {
                return displayEntry.substring(start + 2, end).trim();
            }
        }
        return fallbackName.toLowerCase().replace(" ", "_");
    }

    /**
     * Mở GroupManagementDialog (Quản lý nhóm chat & phân quyền)
     */
    public void openGroupManagementDialog(ChatDataModels.Conversation group) {
        if (group == null || !group.isGroup()) return;
        List<String> friends = sidebar.getFriendsPanel().getFriendDisplayList();
        GroupManagementDialog dialog = new GroupManagementDialog(
                this, group, currentUsername, currentDisplayName, friends,
                new GroupManagementDialog.GroupManagementListener() {
                    @Override
                    public void onGroupUpdated(ChatDataModels.Conversation updated) {
                        chatArea.setConversation(updated);
                        chatDetails.setConversation(updated);
                        sidebar.getChatsPanel().refreshConversationList();
                    }

                    @Override
                    public void onLeaveGroup(ChatDataModels.Conversation leftGroup) {
                        leftGroup.removeGroupMember(currentUsername);
                        leftGroup.removeGroupMember(currentDisplayName);
                        sidebar.getChatsPanel().refreshConversationList();
                        ChatDataModels.Conversation defaultConv = sidebar.getChatsPanel().getSelectedConversation();
                        if (defaultConv != null) {
                            chatArea.setConversation(defaultConv);
                            chatDetails.setConversation(defaultConv);
                        }
                    }
                }
        );
        dialog.setVisible(true);
    }

    /**
     * Mở SpamReportDialog (Báo cáo vi phạm / Spam — U10)
     */
    public void openSpamReportDialog(ChatDataModels.Conversation conv) {
        if (conv == null) return;
        SpamReportDialog dialog = new SpamReportDialog(this, conv, currentUsername, report -> {
            if (report.isBlocked()) {
                sidebar.getFriendsPanel().reloadFromDatabase();
                sidebar.getRequestsPanel().reloadFromDatabase();
                sidebar.getSearchPanel().refreshSearch();
            }
            System.out.println("[SPAM REPORT] Đã ghi nhận báo cáo spam đối với: " + report.getTargetName()
                    + " | Lý do: " + report.getReason() + " | Người báo cáo: " + report.getReporter());
        });
        dialog.setVisible(true);
    }

    /**
     * Chặn người dùng từ cột Chi tiết hội thoại (ChatDetailsPanel) lưu thật vào DB và đồng bộ realtime.
     */
    private void handleBlockFromDetails(String targetName) {
        long currentUserId = UserSession.getInstance().getCurrentUserId();
        ChatDataModels.Conversation selectedConv = sidebar.getChatsPanel().getSelectedConversation();

        if (currentUserId <= 0) {
            sidebar.getFriendsPanel().removeFriend(targetName);
            sidebar.getOnlinePanel().removeOnline(targetName);
            JOptionPane.showMessageDialog(this, "Đã chặn " + targetName + " thành công!", "Thông báo", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        SwingWorker<Long, Void> worker = new SwingWorker<>() {
            @Override
            protected Long doInBackground() throws Exception {
                Long targetUserId = null;
                if (selectedConv != null && !selectedConv.isGroup()) {
                    if (selectedConv.getPartnerId() > 0) {
                        targetUserId = selectedConv.getPartnerId();
                    } else if (selectedConv.getPartnerUsername() != null && !selectedConv.getPartnerUsername().isBlank()) {
                        targetUserId = socialDAO.findUserIdByUsername(selectedConv.getPartnerUsername());
                    } else if (selectedConv.getSubtitle() != null && selectedConv.getSubtitle().trim().startsWith("@")) {
                        targetUserId = socialDAO.findUserIdByUsername(selectedConv.getSubtitle().trim());
                    }
                }
                if (targetUserId == null && targetName != null && !targetName.isBlank()) {
                    targetUserId = socialDAO.findUserIdByUsername(targetName);
                    if (targetUserId == null) {
                        targetUserId = socialDAO.findUserIdByFullName(targetName);
                    }
                }
                if (targetUserId == null || targetUserId <= 0) {
                    throw new IllegalArgumentException("Không tìm thấy tài khoản người dùng '" + targetName + "' trong cơ sở dữ liệu.");
                }
                socialDAO.blockUser(currentUserId, targetUserId);
                ChatClient client = UserSession.getInstance().getChatClient();
                if (client != null && client.isConnected()) {
                    client.sendFriendEvent(targetUserId, SocketProtocol.FriendAction.BLOCKED);
                }
                return targetUserId;
            }

            @Override
            protected void done() {
                try {
                    get();
                    sidebar.getFriendsPanel().reloadFromDatabase();
                    sidebar.getRequestsPanel().reloadFromDatabase();
                    sidebar.getSearchPanel().refreshSearch();
                    JOptionPane.showMessageDialog(
                            UserMainFrame.this,
                            "Đã chặn và hủy kết bạn với " + targetName + " thành công!",
                            "Đã chặn",
                            JOptionPane.INFORMATION_MESSAGE
                    );
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    JOptionPane.showMessageDialog(
                            UserMainFrame.this,
                            "Không thể chặn người dùng:\n" + (cause != null ? cause.getMessage() : ex.getMessage()),
                            "Lỗi hệ thống",
                            JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        };
        worker.execute();
    }

    /**
     * Mở GlobalSearchDialog (Tìm kiếm chuỗi tin nhắn trên toàn bộ các cuộc trò chuyện — U11g)
     */
    public void openGlobalSearchDialog() {
        List<ChatDataModels.Conversation> allConvs = sidebar.getChatsPanel().getAllConversations();
        final GlobalSearchDialog[] dialogHolder = new GlobalSearchDialog[1];
        GlobalSearchDialog dialog = new GlobalSearchDialog(this, allConvs, (conversation, message, messageIndex) -> {
            if (conversation == null) return;
            String activeKeyword = dialogHolder[0] != null ? dialogHolder[0].getCurrentKeyword() : null;

            ChatDataModels.Conversation targetConv = sidebar.getChatsPanel().findMatchingConversation(conversation);
            if (targetConv == null) {
                targetConv = sidebar.getChatsPanel().upsertConversationAtTop(conversation, true);
            }

            sidebar.selectTab(0);
            sidebar.getChatsPanel().selectConversation(targetConv.getId());
            chatDetails.setConversation(targetConv);

            Long targetMessageId = (message != null && message.getDbId() > 0) ? message.getDbId() : null;
            chatArea.loadConversationFromDatabase(targetConv, targetMessageId, messageIndex, activeKeyword);
        });
        dialogHolder[0] = dialog;
        dialog.setVisible(true);
    }

    private void attachSessionListeners() {
        // Đóng kết nối Socket sạch sẽ khi người dùng đóng cửa sổ ứng dụng
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                detachSessionListeners();
                UserSession.getInstance().logout();
            }
        });

        ChatClient chatClient = UserSession.getInstance().getChatClient();
        if (chatClient != null) {
            sessionEventListener = new ChatClient.ChatEventListener() {
                @Override
                public void onConnected() {
                    new Thread(chatClient::requestOnlineList, "ChatClient-RefreshOnlineList").start();
                }

                @Override
                public void onOnlineList(Set<Long> onlineUserIds) {
                    syncOnlineUsersAcrossUI(onlineUserIds);
                }

                @Override
                public void onPresenceUpdate(long userId, String username, String fullName, boolean online) {
                    syncSingleUserPresenceAcrossUI(userId, username, online);
                }

                @Override
                public void onPrivateMessage(SocketProtocol.Packet packet) {
                    handleRealtimePrivateMessage(packet);
                }

                @Override
                public void onGroupMessage(SocketProtocol.Packet packet) {
                    handleRealtimeGroupMessage(packet);
                }

                @Override
                public void onFriendEvent(SocketProtocol.Packet packet) {
                    handleRealtimeFriendEvent(packet);
                }

                @Override
                public void onGroupEvent(SocketProtocol.Packet packet) {
                    sidebar.getChatsPanel().reloadFromDatabase(false);
                }

                @Override
                public void onForceLogout(String reason) {
                    detachSessionListeners();
                    UserSession.getInstance().logout();
                    JOptionPane.showMessageDialog(
                            UserMainFrame.this,
                            reason,
                            "Phiên đăng nhập đã kết thúc",
                            JOptionPane.WARNING_MESSAGE
                    );
                    dispose();
                    SwingUtilities.invokeLater(() -> {
                        LoginFrame loginFrame = new LoginFrame();
                        loginFrame.setVisible(true);
                    });
                }
            };
            chatClient.addListener(sessionEventListener);
        }
    }

    private void syncOnlineUsersAcrossUI(Set<Long> onlineUserIds) {
        sidebar.getFriendsPanel().applyOnlineSet(onlineUserIds);
        sidebar.getSearchPanel().applyOnlineSet(onlineUserIds);

        boolean chatsChanged = false;
        for (ChatDataModels.Conversation c : sidebar.getChatsPanel().getAllConversations()) {
            if (!c.isGroup() && c.getPartnerId() > 0) {
                boolean isOnline = onlineUserIds != null && onlineUserIds.contains(c.getPartnerId());
                if (c.isOnline() != isOnline) {
                    c.setOnline(isOnline);
                    chatsChanged = true;
                }
            } else if (c.isGroup()) {
                for (ChatDataModels.GroupMember gm : c.getGroupMembers()) {
                    if (gm.getUserId() > 0) {
                        boolean isOnline = onlineUserIds != null && onlineUserIds.contains(gm.getUserId());
                        if (gm.isOnline() != isOnline) {
                            gm.setOnline(isOnline);
                            chatsChanged = true;
                        }
                    }
                }
            }
        }
        if (chatsChanged) {
            sidebar.getChatsPanel().refreshConversationList();
            ChatDataModels.Conversation selected = chatArea.getCurrentConversation();
            if (selected != null) {
                chatArea.getHeaderPanel().updateConversation(selected);
                chatDetails.setConversation(selected);
            }
        }
    }

    private void syncSingleUserPresenceAcrossUI(long userId, String username, boolean online) {
        sidebar.getFriendsPanel().updateUserPresence(userId, online);
        sidebar.getSearchPanel().updateUserPresence(userId, online);

        boolean chatsChanged = false;
        for (ChatDataModels.Conversation c : sidebar.getChatsPanel().getAllConversations()) {
            if (!c.isGroup()) {
                boolean matched = (userId > 0 && c.getPartnerId() == userId)
                        || (username != null && !username.isBlank()
                        && (username.equalsIgnoreCase(c.getPartnerUsername())
                        || ("@" + username).equalsIgnoreCase(c.getSubtitle())));
                if (matched && c.isOnline() != online) {
                    c.setOnline(online);
                    chatsChanged = true;
                }
            } else {
                for (ChatDataModels.GroupMember gm : c.getGroupMembers()) {
                    boolean matched = (userId > 0 && gm.getUserId() == userId)
                            || (username != null && !username.isBlank() && username.equalsIgnoreCase(gm.getUsername()));
                    if (matched && gm.isOnline() != online) {
                        gm.setOnline(online);
                        chatsChanged = true;
                    }
                }
            }
        }
        if (chatsChanged) {
            sidebar.getChatsPanel().refreshConversationList();
            ChatDataModels.Conversation selected = chatArea.getCurrentConversation();
            if (selected != null) {
                chatArea.getHeaderPanel().updateConversation(selected);
                chatDetails.setConversation(selected);
            }
        }
    }

    /**
     * Xử lý tin nhắn 1-1 thời gian thực ({@code CHAT_PRIVATE}) nhận từ {@link ChatClient} (U11a).
     */
    private void handleRealtimePrivateMessage(SocketProtocol.Packet packet) {
        if (packet == null || packet.getSenderId() == null) {
            return;
        }
        long currentUserId = UserSession.getInstance().getCurrentUserId();
        long senderId = packet.getSenderId();
        if (senderId <= 0 || senderId == currentUserId) {
            return;
        }

        long messageId = packet.getMessageId() != null ? packet.getMessageId() : -1L;
        String senderName = (packet.getSenderName() != null && !packet.getSenderName().isBlank())
                ? packet.getSenderName()
                : ("User #" + senderId);
        String content = packet.getContent() != null ? packet.getContent() : "";
        Timestamp sentAt = MessageDAO.parsePacketTimestamp(packet.getTimestamp());
        String timeBubble = MessageDAO.formatMessageTime(sentAt);
        String timeConv = MessageDAO.formatConversationTime(sentAt);

        ChatDataModels.ChatMessage incomingMsg = new ChatDataModels.ChatMessage(
                messageId,
                senderId,
                senderId,
                -1L,
                senderName,
                content,
                timeBubble,
                sentAt,
                false,
                false,
                null,
                null
        );

        ChatDataModels.Conversation existing = sidebar.getChatsPanel().findDirectConversation(senderId, null);
        if (existing != null) {
            existing.setOnline(true);
            boolean isCurrentlyOpen = (chatArea.getCurrentConversation() == existing);
            if (isCurrentlyOpen || existing.isMessagesLoaded()) {
                chatArea.appendRealtimeMessage(existing, incomingMsg);
            }
            sidebar.getChatsPanel().updateConversationPreview(
                    existing.getId(), content, timeConv, !isCurrentlyOpen, true);
            if (isCurrentlyOpen) {
                chatArea.getHeaderPanel().updateConversation(existing);
                chatDetails.setConversation(existing);
            }
            return;
        }

        // Cuộc hội thoại chưa có trên Sidebar -> nạp metadata đối phương từ DB trên luồng nền rồi chèn lên đầu
        ChatClient client = UserSession.getInstance().getChatClient();
        Set<Long> onlineSnapshot = (client != null && client.isConnected())
                ? client.getOnlineUserIds()
                : Collections.emptySet();

        SwingWorker<ChatDataModels.Conversation, Void> worker = new SwingWorker<>() {
            @Override
            protected ChatDataModels.Conversation doInBackground() throws Exception {
                return messageDAO.getDirectConversationMeta(senderId, onlineSnapshot);
            }

            @Override
            protected void done() {
                ChatDataModels.Conversation conv = null;
                try {
                    conv = get();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ignored) {
                }

                if (conv == null) {
                    conv = new ChatDataModels.Conversation(
                            ChatDataModels.Conversation.directKey(senderId),
                            senderName,
                            "@user_" + senderId,
                            content,
                            timeConv,
                            1,
                            false,
                            true,
                            false
                    );
                    conv.setDbId(senderId);
                    conv.setPartnerId(senderId);
                }

                conv.setOnline(true);
                conv.setLastMessage(content);
                conv.setLastMessageTime(timeConv);
                conv.setLastActivityAt(sentAt);

                ChatDataModels.Conversation merged = sidebar.getChatsPanel().upsertConversationAtTop(conv, false);
                boolean isOpen = (chatArea.getCurrentConversation() == merged);
                if (isOpen || merged.isMessagesLoaded()) {
                    chatArea.appendRealtimeMessage(merged, incomingMsg);
                }
                sidebar.getChatsPanel().updateConversationPreview(
                        merged.getId(), content, timeConv, !isOpen, true);
            }
        };
        worker.execute();
    }

    /**
     * Xử lý tin nhắn nhóm thời gian thực ({@code CHAT_GROUP}) nhận từ {@link ChatClient}.
     */
    private void handleRealtimeGroupMessage(SocketProtocol.Packet packet) {
        if (packet == null || packet.getGroupId() == null || packet.getSenderId() == null) {
            return;
        }
        long currentUserId = UserSession.getInstance().getCurrentUserId();
        long senderId = packet.getSenderId();
        if (senderId == currentUserId) {
            return;
        }

        long groupId = packet.getGroupId();
        long messageId = packet.getMessageId() != null ? packet.getMessageId() : -1L;
        String senderName = (packet.getSenderName() != null && !packet.getSenderName().isBlank())
                ? packet.getSenderName()
                : ("User #" + senderId);
        boolean encrypted = packet.isEncrypted();
        String displayContent = encrypted ? "[Tin nhắn được mã hóa]" : (packet.getContent() != null ? packet.getContent() : "");
        Timestamp sentAt = MessageDAO.parsePacketTimestamp(packet.getTimestamp());
        String timeBubble = MessageDAO.formatMessageTime(sentAt);
        String timeConv = MessageDAO.formatConversationTime(sentAt);

        ChatDataModels.ChatMessage incomingMsg = new ChatDataModels.ChatMessage(
                messageId,
                senderId,
                -1L,
                groupId,
                senderName,
                displayContent,
                timeBubble,
                sentAt,
                false,
                encrypted,
                packet.getIv(),
                packet.getKeyVersion()
        );

        ChatDataModels.Conversation existing = sidebar.getChatsPanel().findGroupConversation(groupId);
        if (existing != null) {
            boolean isCurrentlyOpen = (chatArea.getCurrentConversation() == existing);
            if (isCurrentlyOpen || existing.isMessagesLoaded()) {
                chatArea.appendRealtimeMessage(existing, incomingMsg);
            }
            sidebar.getChatsPanel().updateConversationPreview(
                    existing.getId(), senderName + ": " + displayContent, timeConv, !isCurrentlyOpen, true);
            if (isCurrentlyOpen) {
                chatDetails.setConversation(existing);
            }
        } else {
            sidebar.getChatsPanel().reloadFromDatabase(false);
        }
    }

    private void handleRealtimeFriendEvent(SocketProtocol.Packet packet) {
        if (packet == null) return;
        String action = packet.getAction();
        if (action == null) {
            sidebar.loadInitialSocialData();
            return;
        }
        switch (action) {
            case SocketProtocol.FriendAction.REQUEST_SENT:
                sidebar.getRequestsPanel().reloadFromDatabase();
                sidebar.getSearchPanel().refreshSearch();
                break;

            case SocketProtocol.FriendAction.REQUEST_ACCEPTED:
                sidebar.getFriendsPanel().reloadFromDatabase();
                sidebar.getRequestsPanel().reloadFromDatabase();
                sidebar.getSearchPanel().refreshSearch();
                break;

            case SocketProtocol.FriendAction.REQUEST_REJECTED:
                sidebar.getRequestsPanel().reloadFromDatabase();
                sidebar.getSearchPanel().refreshSearch();
                break;

            case SocketProtocol.FriendAction.UNFRIENDED:
                sidebar.getFriendsPanel().reloadFromDatabase();
                sidebar.getSearchPanel().refreshSearch();
                break;

            case SocketProtocol.FriendAction.BLOCKED:
                sidebar.getFriendsPanel().reloadFromDatabase();
                sidebar.getRequestsPanel().reloadFromDatabase();
                sidebar.getSearchPanel().refreshSearch();
                break;

            default:
                sidebar.loadInitialSocialData();
                break;
        }
    }

    private void detachSessionListeners() {
        ChatClient chatClient = UserSession.getInstance().getChatClient();
        if (chatClient != null && sessionEventListener != null) {
            chatClient.removeListener(sessionEventListener);
        }
        sessionEventListener = null;
    }

    /**
     * Xử lý Đăng xuất -> Đóng kết nối Socket, xóa UserSession và quay lại LoginFrame
     */
    private void handleLogout() {
        detachSessionListeners();
        UserSession.getInstance().logout();
        dispose();
        SwingUtilities.invokeLater(() -> {
            LoginFrame loginFrame = new LoginFrame();
            loginFrame.setVisible(true);
        });
    }

    // =========================================================================
    // GETTERS
    // =========================================================================
    public UserSidebar getSidebar() { return sidebar; }
    public ChatAreaPanel getChatArea() { return chatArea; }
    public ChatDetailsPanel getChatDetails() { return chatDetails; }
    public JSplitPane getMainSplit() { return mainSplit; }
    public JSplitPane getRightSplit() { return rightSplit; }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            UserMainFrame frame = new UserMainFrame();
            frame.setVisible(true);
        });
    }
}
