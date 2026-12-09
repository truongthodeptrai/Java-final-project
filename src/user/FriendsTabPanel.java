package user;

import server.SocketProtocol;
import user.dao.SocialDAO;
import user.service.ChatClient;
import user.service.UserSession;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Tab 2: Danh sách bạn bè (FriendsTabPanel — U6a–d).
 *
 * <p>Tải danh sách bạn bè từ view {@code v_friend_edges} trong PostgreSQL qua {@link SocialDAO},
 * hiển thị trạng thái trực tuyến/ngoại tuyến thời gian thực theo {@link ChatClient},
 * hỗ trợ lọc theo tên (không dấu), Nhắn tin, Hủy kết bạn và Chặn & hủy kết bạn.
 */
public class FriendsTabPanel extends JPanel {

    private static final String FILTER_PLACEHOLDER = "Lọc bạn bè theo tên...";

    private final UserSidebar sidebar;
    private final SocialDAO socialDAO = new SocialDAO();
    private final JPanel listContainer;
    private final List<ChatDataModels.Friend> friends = new ArrayList<>();
    private final List<FriendItemPanel> itemPanels = new ArrayList<>();
    private final JLabel lblCount;
    private final JTextField txtFilterFriends;
    private final AtomicLong loadSequence = new AtomicLong(0);
    private String currentFilterQuery = "";

    public FriendsTabPanel(UserSidebar sidebar) {
        this.sidebar = sidebar;
        setLayout(new BorderLayout());
        setBackground(UserUITheme.COLOR_CARD_BACKGROUND);

        // Sub-header đếm số lượng bạn bè & ô lọc theo tên
        JPanel subHeader = new JPanel();
        subHeader.setLayout(new BoxLayout(subHeader, BoxLayout.Y_AXIS));
        subHeader.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
        subHeader.setBorder(new EmptyBorder(10, 14, 8, 14));

        JPanel titleRow = new JPanel(new BorderLayout());
        titleRow.setOpaque(false);
        lblCount = new JLabel("Tất cả bạn bè (0)");
        lblCount.setFont(UserUITheme.FONT_BODY_BOLD);
        lblCount.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
        titleRow.add(lblCount, BorderLayout.WEST);

        JButton btnAddFriend = new JButton("+ Thêm bạn");
        btnAddFriend.setFont(UserUITheme.FONT_SMALL_BOLD);
        btnAddFriend.setForeground(UserUITheme.COLOR_PRIMARY);
        btnAddFriend.setBackground(new Color(235, 243, 255));
        btnAddFriend.setFocusPainted(false);
        btnAddFriend.setBorderPainted(false);
        btnAddFriend.setCursor(new Cursor(Cursor.HAND_CURSOR));
        btnAddFriend.setBorder(new EmptyBorder(4, 10, 4, 10));
        btnAddFriend.setToolTipText("Tìm kiếm người dùng và gửi lời mời kết bạn (U6b)");
        btnAddFriend.addActionListener(e -> {
            if (sidebar != null) sidebar.selectTab(4); // Chuyển sang Tab Tìm kiếm (Search)
        });
        titleRow.add(btnAddFriend, BorderLayout.EAST);
        subHeader.add(titleRow);
        subHeader.add(Box.createVerticalStrut(6));

        txtFilterFriends = UserUITheme.createTextField(FILTER_PLACEHOLDER);
        txtFilterFriends.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        txtFilterFriends.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) { filter(txtFilterFriends.getText()); }
            @Override
            public void removeUpdate(DocumentEvent e) { filter(txtFilterFriends.getText()); }
            @Override
            public void changedUpdate(DocumentEvent e) { filter(txtFilterFriends.getText()); }
        });
        subHeader.add(txtFilterFriends);

        add(subHeader, BorderLayout.NORTH);

        // Container danh sách
        listContainer = new JPanel();
        listContainer.setLayout(new BoxLayout(listContainer, BoxLayout.Y_AXIS));
        listContainer.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);

        renderList();

        JScrollPane scrollPane = new JScrollPane(listContainer);
        scrollPane.setBorder(null);
        scrollPane.getVerticalScrollBar().setUnitIncrement(14);
        scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        add(scrollPane, BorderLayout.CENTER);
    }

    /**
     * Tải lại toàn bộ danh sách bạn bè từ PostgreSQL (v_friend_edges) trên SwingWorker.
     */
    public void reloadFromDatabase() {
        long currentUserId = UserSession.getInstance().getCurrentUserId();
        if (currentUserId <= 0) {
            friends.clear();
            renderList();
            syncOnlineTab();
            return;
        }

        final long seq = loadSequence.incrementAndGet();
        final Set<Long> onlineSnapshot = getRealtimeOnlineUserIds();

        SwingWorker<List<ChatDataModels.Friend>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<ChatDataModels.Friend> doInBackground() throws Exception {
                return socialDAO.getFriends(currentUserId, "", onlineSnapshot);
            }

            @Override
            protected void done() {
                if (seq != loadSequence.get()) {
                    return;
                }
                try {
                    List<ChatDataModels.Friend> loaded = get();
                    Set<Long> latestOnline = getRealtimeOnlineUserIds();
                    for (ChatDataModels.Friend f : loaded) {
                        boolean online = latestOnline.contains(f.getUserId());
                        f.setOnline(online);
                        f.setStatusText(online ? "Đang hoạt động" : "Ngoại tuyến");
                    }
                    friends.clear();
                    friends.addAll(loaded);
                    renderList();
                    syncOnlineTab();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    String detail = (cause != null && cause.getMessage() != null)
                            ? cause.getMessage()
                            : "Không thể tải danh sách bạn bè từ cơ sở dữ liệu.";
                    showEmptyMessage("Lỗi tải danh sách bạn bè: " + detail);
                }
            }
        };
        worker.execute();
    }

    /**
     * Cập nhật hàng loạt trạng thái online/offline khi nhận gói {@code ONLINE_LIST} từ {@link ChatClient}.
     */
    public void applyOnlineSet(Set<Long> onlineUserIds) {
        Set<Long> onlineSet = onlineUserIds != null ? onlineUserIds : Collections.emptySet();
        for (ChatDataModels.Friend f : friends) {
            boolean online = onlineSet.contains(f.getUserId());
            f.setOnline(online);
            f.setStatusText(online ? "Đang hoạt động" : "Ngoại tuyến");
        }
        renderList();
        syncOnlineTab();
    }

    /**
     * Cập nhật trạng thái online/offline tức thời của 1 bạn bè khi nhận {@code PRESENCE_UPDATE}.
     */
    public void updateUserPresence(long userId, boolean online) {
        boolean changed = false;
        for (ChatDataModels.Friend f : friends) {
            if (f.getUserId() == userId) {
                if (f.isOnline() != online) {
                    f.setOnline(online);
                    f.setStatusText(online ? "Đang hoạt động" : "Ngoại tuyến");
                    changed = true;
                }
                break;
            }
        }
        if (changed) {
            renderList();
            syncOnlineTab();
        }
    }

    private void syncOnlineTab() {
        if (sidebar != null && sidebar.getOnlinePanel() != null) {
            sidebar.getOnlinePanel().syncFromFriends(friends);
        }
    }

    private Set<Long> getRealtimeOnlineUserIds() {
        ChatClient client = UserSession.getInstance().getChatClient();
        return client != null ? client.getOnlineUserIds() : Collections.emptySet();
    }

    private void renderList() {
        listContainer.removeAll();
        itemPanels.clear();

        if (friends.isEmpty()) {
            showEmptyMessage("Chưa có bạn bè nào. Hãy tìm kiếm để kết bạn!");
        } else {
            for (ChatDataModels.Friend f : friends) {
                FriendItemPanel item = new FriendItemPanel(f);
                itemPanels.add(item);
            }
            applyFilterToContainer(currentFilterQuery);
        }

        lblCount.setText("Tất cả bạn bè (" + friends.size() + ")");
        listContainer.revalidate();
        listContainer.repaint();
    }

    private void showEmptyMessage(String message) {
        listContainer.removeAll();
        JPanel emptyPanel = new JPanel(new GridBagLayout());
        emptyPanel.setOpaque(false);
        emptyPanel.setBorder(new EmptyBorder(24, 16, 24, 16));
        JLabel lblEmpty = new JLabel(message);
        lblEmpty.setFont(UserUITheme.FONT_BODY);
        lblEmpty.setForeground(UserUITheme.COLOR_TEXT_MUTED);
        emptyPanel.add(lblEmpty);
        listContainer.add(emptyPanel);
        listContainer.revalidate();
        listContainer.repaint();
    }

    public void filter(String query) {
        String q = query != null ? query.trim() : "";
        if (q.equals(FILTER_PLACEHOLDER)) {
            q = "";
        }
        this.currentFilterQuery = q;
        if (friends.isEmpty()) {
            return;
        }
        applyFilterToContainer(q);
    }

    private void applyFilterToContainer(String query) {
        listContainer.removeAll();
        String normQuery = normalizeVietnamese(query);

        boolean any = false;
        for (FriendItemPanel item : itemPanels) {
            String normName = normalizeVietnamese(item.friend.getFullName());
            String normUser = normalizeVietnamese(item.friend.getUsername());
            if (normQuery.isEmpty() || normName.contains(normQuery) || normUser.contains(normQuery)) {
                listContainer.add(item);
                any = true;
            }
        }

        if (!any && !friends.isEmpty()) {
            JPanel emptyPanel = new JPanel(new GridBagLayout());
            emptyPanel.setOpaque(false);
            emptyPanel.setBorder(new EmptyBorder(24, 16, 24, 16));
            JLabel lblEmpty = new JLabel("Không tìm thấy bạn bè phù hợp.");
            lblEmpty.setFont(UserUITheme.FONT_BODY);
            lblEmpty.setForeground(UserUITheme.COLOR_TEXT_MUTED);
            emptyPanel.add(lblEmpty);
            listContainer.add(emptyPanel);
        }

        listContainer.revalidate();
        listContainer.repaint();
    }

    public void addFriend(ChatDataModels.Friend f) {
        if (f == null) return;
        friends.removeIf(existing -> (f.getUserId() > 0 && existing.getUserId() == f.getUserId())
                || existing.getUsername().equalsIgnoreCase(f.getUsername()));
        friends.add(0, f);
        renderList();
        syncOnlineTab();
    }

    public void removeFriend(String usernameOrFullName) {
        if (usernameOrFullName == null) return;
        String target = usernameOrFullName.trim().replaceFirst("^@", "");
        friends.removeIf(f -> f.getUsername().equalsIgnoreCase(target)
                || f.getFullName().equalsIgnoreCase(target));
        renderList();
        syncOnlineTab();
    }

    public void removeFriendById(long userId) {
        friends.removeIf(f -> f.getUserId() == userId);
        renderList();
        syncOnlineTab();
    }

    public List<ChatDataModels.Friend> getFriends() {
        return Collections.unmodifiableList(friends);
    }

    public List<String> getFriendDisplayList() {
        List<String> list = new ArrayList<>();
        for (ChatDataModels.Friend f : friends) {
            list.add(f.getFullName() + " (@" + f.getUsername() + ")");
        }
        return list;
    }

    private void handleUnfriend(ChatDataModels.Friend friend, JButton triggerBtn) {
        int choice = JOptionPane.showConfirmDialog(
                this,
                "Bạn có chắc chắn muốn hủy kết bạn với " + friend.getFullName() + " (@" + friend.getUsername() + ")?",
                "Xác nhận hủy kết bạn",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
        );
        if (choice != JOptionPane.YES_OPTION) {
            return;
        }

        long currentUserId = UserSession.getInstance().getCurrentUserId();
        if (currentUserId <= 0 || friend.getUserId() <= 0) {
            removeFriend(friend.getUsername());
            return;
        }

        triggerBtn.setEnabled(false);
        SwingWorker<Boolean, Void> worker = new SwingWorker<>() {
            @Override
            protected Boolean doInBackground() throws Exception {
                boolean removed = socialDAO.unfriend(currentUserId, friend.getUserId());
                ChatClient client = UserSession.getInstance().getChatClient();
                if (client != null && client.isConnected()) {
                    client.sendFriendEvent(friend.getUserId(), SocketProtocol.FriendAction.UNFRIENDED);
                }
                return removed;
            }

            @Override
            protected void done() {
                triggerBtn.setEnabled(true);
                try {
                    get();
                    removeFriendById(friend.getUserId());
                    if (sidebar != null && sidebar.getSearchPanel() != null) {
                        sidebar.getSearchPanel().refreshSearch();
                    }
                    JOptionPane.showMessageDialog(
                            FriendsTabPanel.this,
                            "Đã hủy kết bạn với " + friend.getFullName() + " (@" + friend.getUsername() + ").",
                            "Thông báo",
                            JOptionPane.INFORMATION_MESSAGE
                    );
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    JOptionPane.showMessageDialog(
                            FriendsTabPanel.this,
                            "Không thể hủy kết bạn:\n" + (cause != null ? cause.getMessage() : ex.getMessage()),
                            "Lỗi hệ thống",
                            JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        };
        worker.execute();
    }

    private void handleBlockFriend(ChatDataModels.Friend friend, JButton triggerBtn) {
        int choice = JOptionPane.showConfirmDialog(
                this,
                "Chặn người dùng " + friend.getFullName() + " (@" + friend.getUsername() + ")?\n\n"
                        + "Hành động này sẽ hủy kết bạn, xóa các lời mời kết bạn liên quan\n"
                        + "và người này sẽ KHÔNG THỂ tìm thấy hay gửi lời mời kết bạn lại cho bạn.",
                "Xác nhận chặn tài khoản",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.ERROR_MESSAGE
        );
        if (choice != JOptionPane.YES_OPTION) {
            return;
        }

        long currentUserId = UserSession.getInstance().getCurrentUserId();
        if (currentUserId <= 0 || friend.getUserId() <= 0) {
            removeFriend(friend.getUsername());
            return;
        }

        triggerBtn.setEnabled(false);
        SwingWorker<Boolean, Void> worker = new SwingWorker<>() {
            @Override
            protected Boolean doInBackground() throws Exception {
                boolean blocked = socialDAO.blockUser(currentUserId, friend.getUserId());
                ChatClient client = UserSession.getInstance().getChatClient();
                if (client != null && client.isConnected()) {
                    client.sendFriendEvent(friend.getUserId(), SocketProtocol.FriendAction.BLOCKED);
                }
                return blocked;
            }

            @Override
            protected void done() {
                triggerBtn.setEnabled(true);
                try {
                    get();
                    removeFriendById(friend.getUserId());
                    if (sidebar != null) {
                        if (sidebar.getRequestsPanel() != null) {
                            sidebar.getRequestsPanel().reloadFromDatabase();
                        }
                        if (sidebar.getSearchPanel() != null) {
                            sidebar.getSearchPanel().refreshSearch();
                        }
                    }
                    JOptionPane.showMessageDialog(
                            FriendsTabPanel.this,
                            "Đã chặn và hủy kết bạn với @" + friend.getUsername() + " thành công!",
                            "Đã chặn",
                            JOptionPane.INFORMATION_MESSAGE
                    );
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    JOptionPane.showMessageDialog(
                            FriendsTabPanel.this,
                            "Không thể chặn người dùng:\n" + (cause != null ? cause.getMessage() : ex.getMessage()),
                            "Lỗi hệ thống",
                            JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        };
        worker.execute();
    }

    private static String normalizeVietnamese(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        String nfd = Normalizer.normalize(input, Normalizer.Form.NFD);
        return nfd.replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd')
                .replace('Đ', 'D')
                .toLowerCase();
    }

    /**
     * Từng dòng mục bạn bè
     */
    private class FriendItemPanel extends JPanel {
        private final ChatDataModels.Friend friend;

        public FriendItemPanel(ChatDataModels.Friend friend) {
            this.friend = friend;
            setLayout(new BorderLayout(10, 0));
            setOpaque(true);
            setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 64));
            setBorder(new CompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(240, 243, 248)),
                    new EmptyBorder(10, 14, 10, 14)
            ));

            // Left: Avatar
            AvatarComponent avt = new AvatarComponent(friend.getFullName(), 38, friend.getAvatarColor(), false, friend.isOnline());
            add(avt, BorderLayout.WEST);

            // Center: Tên, Username và Trạng thái
            JPanel centerBox = new JPanel(new GridLayout(2, 1, 0, 2));
            centerBox.setOpaque(false);

            JLabel lblName = new JLabel(friend.getFullName());
            lblName.setFont(UserUITheme.FONT_BODY_BOLD);
            lblName.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
            lblName.setToolTipText(friend.getFullName() + " (@" + friend.getUsername() + ")");

            JPanel subStatus = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            subStatus.setOpaque(false);

            JLabel dot = new JLabel("●");
            dot.setFont(new Font("Arial", Font.PLAIN, 9));
            dot.setForeground(friend.isOnline() ? UserUITheme.COLOR_STATUS_ONLINE : UserUITheme.COLOR_STATUS_OFFLINE);

            JLabel lblSub = new JLabel(friend.getStatusText());
            lblSub.setFont(UserUITheme.FONT_SMALL);
            lblSub.setForeground(friend.isOnline() ? UserUITheme.COLOR_STATUS_ONLINE : UserUITheme.COLOR_TEXT_MUTED);

            subStatus.add(dot);
            subStatus.add(lblSub);

            centerBox.add(lblName);
            centerBox.add(subStatus);
            add(centerBox, BorderLayout.CENTER);

            // Right: 3 Nút thao tác (Chat, Hủy bạn, Chặn)
            JPanel actionBox = new JPanel(new FlowLayout(FlowLayout.RIGHT, 3, 0));
            actionBox.setOpaque(false);

            // 1. Nút Chat
            JButton btnChat = new JButton("Chat");
            btnChat.setFont(UserUITheme.FONT_SMALL_BOLD);
            btnChat.setToolTipText("Nhắn tin với " + friend.getFullName());
            btnChat.setForeground(UserUITheme.COLOR_PRIMARY);
            btnChat.setBackground(new Color(235, 243, 255));
            btnChat.setFocusPainted(false);
            btnChat.setBorderPainted(false);
            btnChat.setCursor(new Cursor(Cursor.HAND_CURSOR));
            btnChat.setBorder(new EmptyBorder(4, 6, 4, 6));
            btnChat.addActionListener(e -> {
                if (sidebar != null) sidebar.startChatWithFriend(friend);
            });

            // 2. Nút Hủy kết bạn
            JButton btnUnfriend = new JButton("Hủy bạn");
            btnUnfriend.setFont(UserUITheme.FONT_SMALL);
            btnUnfriend.setToolTipText("Hủy kết bạn");
            btnUnfriend.setForeground(UserUITheme.COLOR_TEXT_SECONDARY);
            btnUnfriend.setBackground(new Color(245, 247, 250));
            btnUnfriend.setFocusPainted(false);
            btnUnfriend.setBorderPainted(false);
            btnUnfriend.setCursor(new Cursor(Cursor.HAND_CURSOR));
            btnUnfriend.setBorder(new EmptyBorder(4, 5, 4, 5));
            btnUnfriend.addActionListener(e -> handleUnfriend(friend, btnUnfriend));

            // 3. Nút Block (Chặn)
            JButton btnBlock = new JButton("Chặn");
            btnBlock.setFont(UserUITheme.FONT_SMALL_BOLD);
            btnBlock.setToolTipText("Chặn tài khoản (Hủy kết bạn & chặn vĩnh viễn)");
            btnBlock.setForeground(Color.WHITE);
            btnBlock.setBackground(UserUITheme.COLOR_DANGER);
            btnBlock.setFocusPainted(false);
            btnBlock.setBorderPainted(false);
            btnBlock.setCursor(new Cursor(Cursor.HAND_CURSOR));
            btnBlock.setBorder(new EmptyBorder(4, 6, 4, 6));
            btnBlock.addActionListener(e -> handleBlockFriend(friend, btnBlock));

            actionBox.add(btnChat);
            actionBox.add(btnUnfriend);
            actionBox.add(btnBlock);
            add(actionBox, BorderLayout.EAST);
        }
    }
}
