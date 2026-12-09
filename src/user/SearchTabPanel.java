package user;

import server.SocketProtocol;
import user.dao.SocialDAO;
import user.service.ChatClient;
import user.service.UserSession;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Tab 5: Tìm kiếm người dùng hệ thống (SearchTabPanel — U9).
 *
 * <p>Tìm kiếm người dùng theo {@code username} hoặc {@code full_name} không dấu ({@code f_unaccent}),
 * tuyệt đối ẩn người dùng đã chặn mình và người dùng đã soft-delete; chặn gửi kết bạn nếu bị block;
 * hỗ trợ <b>Kết bạn</b>, <b>Nhắn tin</b> và <b>+ Nhóm</b> (chọn sẵn người đó trong {@link CreateGroupDialog}).
 */
public class SearchTabPanel extends JPanel {

    private static final String SEARCH_PLACEHOLDER = "Nhập tên hoặc @username cần tìm...";

    private final UserSidebar sidebar;
    private final SocialDAO socialDAO = new SocialDAO();
    private final JTextField txtSearchInput;
    private final JButton btnSearch;
    private final JPanel resultsContainer;
    private final List<ChatDataModels.SearchUser> searchResults = new ArrayList<>();
    private final AtomicLong searchSequence = new AtomicLong(0);

    public SearchTabPanel(UserSidebar sidebar) {
        this.sidebar = sidebar;
        setLayout(new BorderLayout());
        setBackground(UserUITheme.COLOR_CARD_BACKGROUND);

        // Header ô nhập tìm kiếm
        JPanel searchHeader = new JPanel(new BorderLayout(8, 0));
        searchHeader.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
        searchHeader.setBorder(new EmptyBorder(10, 14, 10, 14));

        txtSearchInput = UserUITheme.createTextField(SEARCH_PLACEHOLDER);
        txtSearchInput.setPreferredSize(new Dimension(200, 36));

        btnSearch = UserUITheme.createPrimaryButton("Tìm");
        btnSearch.setFont(UserUITheme.FONT_SMALL_BOLD);
        btnSearch.setBorder(new EmptyBorder(8, 14, 8, 14));
        btnSearch.addActionListener(e -> executeSearch());

        txtSearchInput.addActionListener(e -> executeSearch());

        searchHeader.add(txtSearchInput, BorderLayout.CENTER);
        searchHeader.add(btnSearch, BorderLayout.EAST);

        add(searchHeader, BorderLayout.NORTH);

        // Container hiển thị kết quả
        resultsContainer = new JPanel();
        resultsContainer.setLayout(new BoxLayout(resultsContainer, BoxLayout.Y_AXIS));
        resultsContainer.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);

        showStatusMessage("Nhập tên hoặc @username rồi nhấn Tìm để khám phá người dùng.");

        JScrollPane scrollPane = new JScrollPane(resultsContainer);
        scrollPane.setBorder(null);
        scrollPane.getVerticalScrollBar().setUnitIncrement(14);
        scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        add(scrollPane, BorderLayout.CENTER);
    }

    /**
     * Thực hiện tìm kiếm người dùng thật từ PostgreSQL qua {@link SocialDAO} trên SwingWorker.
     */
    public void executeSearch() {
        long currentUserId = UserSession.getInstance().getCurrentUserId();
        if (currentUserId <= 0) {
            searchResults.clear();
            showStatusMessage("Vui lòng đăng nhập để tìm kiếm người dùng.");
            return;
        }

        String keyword = getCurrentKeyword();
        final long seq = searchSequence.incrementAndGet();
        final Set<Long> onlineSnapshot = getRealtimeOnlineUserIds();

        btnSearch.setEnabled(false);
        showStatusMessage("Đang tìm kiếm người dùng...");

        SwingWorker<List<ChatDataModels.SearchUser>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<ChatDataModels.SearchUser> doInBackground() throws Exception {
                return socialDAO.searchUsers(currentUserId, keyword, onlineSnapshot);
            }

            @Override
            protected void done() {
                if (seq != searchSequence.get()) {
                    return;
                }
                btnSearch.setEnabled(true);
                try {
                    List<ChatDataModels.SearchUser> loaded = get();
                    Set<Long> latestOnline = getRealtimeOnlineUserIds();
                    for (ChatDataModels.SearchUser u : loaded) {
                        u.setOnline(latestOnline.contains(u.getUserId()));
                    }
                    searchResults.clear();
                    searchResults.addAll(loaded);
                    renderResults();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    String detail = (cause != null && cause.getMessage() != null)
                            ? cause.getMessage()
                            : "Không thể tìm kiếm người dùng từ cơ sở dữ liệu.";
                    showStatusMessage("Lỗi tìm kiếm: " + detail);
                }
            }
        };
        worker.execute();
    }

    /**
     * Làm mới lại kết quả tìm kiếm hiện tại (khi có sự kiện kết bạn / block / hủy kết bạn).
     */
    public void refreshSearch() {
        if (UserSession.getInstance().isLoggedIn()) {
            executeSearch();
        }
    }

    /**
     * Cập nhật chấm online/offline thời gian thực cho các kết quả tìm kiếm đang hiển thị.
     */
    public void applyOnlineSet(Set<Long> onlineUserIds) {
        if (searchResults.isEmpty()) {
            return;
        }
        Set<Long> onlineSet = onlineUserIds != null ? onlineUserIds : Collections.emptySet();
        boolean changed = false;
        for (ChatDataModels.SearchUser u : searchResults) {
            boolean online = onlineSet.contains(u.getUserId());
            if (u.isOnline() != online) {
                u.setOnline(online);
                changed = true;
            }
        }
        if (changed) {
            renderResults();
        }
    }

    /**
     * Cập nhật chấm online/offline thời gian thực cho 1 người dùng cụ thể trong kết quả hiện tại.
     */
    public void updateUserPresence(long userId, boolean online) {
        if (searchResults.isEmpty()) {
            return;
        }
        boolean changed = false;
        for (ChatDataModels.SearchUser u : searchResults) {
            if (u.getUserId() == userId && u.isOnline() != online) {
                u.setOnline(online);
                changed = true;
                break;
            }
        }
        if (changed) {
            renderResults();
        }
    }

    private String getCurrentKeyword() {
        String keyword = txtSearchInput.getText().trim();
        if (keyword.equals(SEARCH_PLACEHOLDER)) {
            return "";
        }
        return keyword;
    }

    private Set<Long> getRealtimeOnlineUserIds() {
        ChatClient client = UserSession.getInstance().getChatClient();
        return client != null ? client.getOnlineUserIds() : Collections.emptySet();
    }

    private void renderResults() {
        resultsContainer.removeAll();

        if (searchResults.isEmpty()) {
            showStatusMessage("Không tìm thấy người dùng phù hợp.");
            return;
        }

        for (ChatDataModels.SearchUser u : searchResults) {
            resultsContainer.add(new SearchResultItemPanel(u));
        }

        resultsContainer.revalidate();
        resultsContainer.repaint();
    }

    private void showStatusMessage(String message) {
        resultsContainer.removeAll();
        JPanel empty = new JPanel(new GridBagLayout());
        empty.setOpaque(false);
        empty.setBorder(new EmptyBorder(24, 16, 24, 16));
        JLabel lblEmpty = new JLabel(message);
        lblEmpty.setFont(UserUITheme.FONT_BODY);
        lblEmpty.setForeground(UserUITheme.COLOR_TEXT_MUTED);
        empty.add(lblEmpty);
        resultsContainer.add(empty);
        resultsContainer.revalidate();
        resultsContainer.repaint();
    }

    private void handleSendFriendRequest(ChatDataModels.SearchUser user, JButton triggerBtn) {
        long currentUserId = UserSession.getInstance().getCurrentUserId();
        if (currentUserId <= 0 || user.getUserId() <= 0) {
            return;
        }

        triggerBtn.setEnabled(false);
        SwingWorker<SocialDAO.SendRequestResult, Void> worker = new SwingWorker<>() {
            @Override
            protected SocialDAO.SendRequestResult doInBackground() throws Exception {
                SocialDAO.SendRequestResult result = socialDAO.sendFriendRequest(currentUserId, user.getUserId());
                ChatClient client = UserSession.getInstance().getChatClient();
                if (client != null && client.isConnected()) {
                    if (result.getStatus() == SocialDAO.SendRequestResult.Status.SENT) {
                        client.sendFriendEvent(user.getUserId(), SocketProtocol.FriendAction.REQUEST_SENT);
                    } else if (result.getStatus() == SocialDAO.SendRequestResult.Status.AUTO_ACCEPTED) {
                        client.sendFriendEvent(user.getUserId(), SocketProtocol.FriendAction.REQUEST_ACCEPTED);
                    }
                }
                return result;
            }

            @Override
            protected void done() {
                triggerBtn.setEnabled(true);
                try {
                    SocialDAO.SendRequestResult result = get();

                    switch (result.getStatus()) {
                        case SENT:
                            user.setPending(true);
                            renderResults();
                            JOptionPane.showMessageDialog(
                                    SearchTabPanel.this,
                                    "Đã gửi lời mời kết bạn đến " + user.getFullName() + " (@" + user.getUsername() + ")!",
                                    "Đã gửi yêu cầu",
                                    JOptionPane.INFORMATION_MESSAGE
                            );
                            break;

                        case AUTO_ACCEPTED:
                            user.setFriend(true);
                            user.setPending(false);
                            user.setIncomingRequest(false);
                            renderResults();
                            if (sidebar != null) {
                                if (sidebar.getFriendsPanel() != null) {
                                    sidebar.getFriendsPanel().reloadFromDatabase();
                                }
                                if (sidebar.getRequestsPanel() != null) {
                                    sidebar.getRequestsPanel().reloadFromDatabase();
                                }
                            }
                            JOptionPane.showMessageDialog(
                                    SearchTabPanel.this,
                                    result.getMessage(),
                                    "Kết bạn thành công",
                                    JOptionPane.INFORMATION_MESSAGE
                            );
                            break;

                        case BLOCKED_BY_TARGET:
                        case BLOCKED_BY_ME:
                        case TARGET_NOT_FOUND:
                            JOptionPane.showMessageDialog(
                                    SearchTabPanel.this,
                                    result.getMessage(),
                                    "Không thể gửi kết bạn",
                                    JOptionPane.WARNING_MESSAGE
                            );
                            executeSearch();
                            break;

                        case ALREADY_FRIENDS:
                            user.setFriend(true);
                            user.setPending(false);
                            renderResults();
                            JOptionPane.showMessageDialog(
                                    SearchTabPanel.this,
                                    result.getMessage(),
                                    "Thông báo",
                                    JOptionPane.INFORMATION_MESSAGE
                            );
                            break;

                        case ALREADY_SENT:
                            user.setPending(true);
                            renderResults();
                            JOptionPane.showMessageDialog(
                                    SearchTabPanel.this,
                                    result.getMessage(),
                                    "Thông báo",
                                    JOptionPane.INFORMATION_MESSAGE
                            );
                            break;
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    JOptionPane.showMessageDialog(
                            SearchTabPanel.this,
                            "Không thể gửi lời mời kết bạn:\n" + (cause != null ? cause.getMessage() : ex.getMessage()),
                            "Lỗi hệ thống",
                            JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        };
        worker.execute();
    }

    /**
     * Từng dòng kết quả tìm kiếm
     */
    private class SearchResultItemPanel extends JPanel {

        public SearchResultItemPanel(ChatDataModels.SearchUser user) {
            setLayout(new BorderLayout(10, 6));
            setOpaque(true);
            setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 96));
            setBorder(new CompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(240, 243, 248)),
                    new EmptyBorder(10, 14, 10, 14)
            ));

            // Left: Avatar có chấm online/offline thực
            AvatarComponent avt = new AvatarComponent(user.getFullName(), 42, user.getAvatarColor(), false, user.isOnline());
            add(avt, BorderLayout.WEST);

            // Center: Thông tin + Hàng nút hành động (tránh cắt chữ khi sidebar rộng 340px)
            JPanel bodyBox = new JPanel();
            bodyBox.setLayout(new BoxLayout(bodyBox, BoxLayout.Y_AXIS));
            bodyBox.setOpaque(false);

            JLabel lblName = new JLabel(user.getFullName());
            lblName.setFont(UserUITheme.FONT_BODY_BOLD);
            lblName.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
            lblName.setAlignmentX(Component.LEFT_ALIGNMENT);

            String locText = (user.getLocation() != null && !user.getLocation().isBlank())
                    ? user.getLocation()
                    : "";
            JLabel lblSub = new JLabel("@" + user.getUsername() + (locText.isEmpty() ? "" : " • " + locText));
            lblSub.setFont(UserUITheme.FONT_SMALL);
            lblSub.setForeground(UserUITheme.COLOR_TEXT_SECONDARY);
            lblSub.setAlignmentX(Component.LEFT_ALIGNMENT);

            bodyBox.add(lblName);
            bodyBox.add(lblSub);
            bodyBox.add(Box.createVerticalStrut(6));

            // Hàng nút hành động (U9: Kết bạn, Nhắn tin, + Nhóm)
            JPanel actionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
            actionRow.setOpaque(false);
            actionRow.setAlignmentX(Component.LEFT_ALIGNMENT);

            JButton btnChat = new JButton("Nhắn tin");
            btnChat.setFont(UserUITheme.FONT_SMALL_BOLD);
            btnChat.setForeground(UserUITheme.COLOR_PRIMARY);
            btnChat.setBackground(new Color(235, 243, 255));
            btnChat.setFocusPainted(false);
            btnChat.setBorderPainted(false);
            btnChat.setCursor(new Cursor(Cursor.HAND_CURSOR));
            btnChat.setBorder(new EmptyBorder(4, 8, 4, 8));
            btnChat.addActionListener(e -> {
                if (sidebar != null) {
                    sidebar.startChatWithUser(
                            user.getUserId(),
                            user.getUsername(),
                            user.getFullName(),
                            user.getEmail(),
                            user.getLocation(),
                            user.isOnline()
                    );
                }
            });
            actionRow.add(btnChat);

            JButton btnGroup = new JButton("+ Nhóm");
            btnGroup.setFont(UserUITheme.FONT_SMALL);
            btnGroup.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
            btnGroup.setBackground(new Color(245, 247, 250));
            btnGroup.setFocusPainted(false);
            btnGroup.setBorderPainted(false);
            btnGroup.setCursor(new Cursor(Cursor.HAND_CURSOR));
            btnGroup.setBorder(new EmptyBorder(4, 8, 4, 8));
            btnGroup.setToolTipText("Tạo nhóm chat mới chọn sẵn " + user.getFullName());
            btnGroup.addActionListener(e -> {
                if (sidebar != null) {
                    sidebar.notifyCreateGroupWithUserRequested(user.getUsername(), user.getFullName());
                }
            });
            actionRow.add(btnGroup);

            // Trạng thái quan hệ bạn bè / Nút gửi lời mời kết bạn
            if (user.isBlockedByMe()) {
                JLabel lblBlocked = new JLabel("Đã chặn");
                lblBlocked.setFont(UserUITheme.FONT_SMALL_BOLD);
                lblBlocked.setForeground(UserUITheme.COLOR_DANGER);
                lblBlocked.setBorder(new EmptyBorder(0, 4, 0, 0));
                actionRow.add(lblBlocked);
            } else if (user.isFriend()) {
                JLabel lblFriend = new JLabel("✓ Bạn bè");
                lblFriend.setFont(UserUITheme.FONT_SMALL_BOLD);
                lblFriend.setForeground(UserUITheme.COLOR_STATUS_ONLINE);
                lblFriend.setBorder(new EmptyBorder(0, 4, 0, 0));
                actionRow.add(lblFriend);
            } else if (user.isPending()) {
                JLabel lblPending = new JLabel("Đã gửi mời");
                lblPending.setFont(UserUITheme.FONT_SMALL);
                lblPending.setForeground(UserUITheme.COLOR_TEXT_MUTED);
                lblPending.setBorder(new EmptyBorder(0, 4, 0, 0));
                actionRow.add(lblPending);
            } else if (user.isIncomingRequest()) {
                JButton btnAccept = new JButton("Đồng ý");
                btnAccept.setFont(UserUITheme.FONT_SMALL_BOLD);
                btnAccept.setForeground(Color.WHITE);
                btnAccept.setBackground(UserUITheme.COLOR_STATUS_ONLINE);
                btnAccept.setFocusPainted(false);
                btnAccept.setBorderPainted(false);
                btnAccept.setCursor(new Cursor(Cursor.HAND_CURSOR));
                btnAccept.setBorder(new EmptyBorder(4, 8, 4, 8));
                btnAccept.setToolTipText("Người này đã gửi lời mời kết bạn cho bạn");
                btnAccept.addActionListener(e -> handleSendFriendRequest(user, btnAccept));
                actionRow.add(btnAccept);
            } else {
                JButton btnAdd = new JButton("Kết bạn");
                btnAdd.setFont(UserUITheme.FONT_SMALL_BOLD);
                btnAdd.setForeground(Color.WHITE);
                btnAdd.setBackground(UserUITheme.COLOR_STATUS_ONLINE);
                btnAdd.setFocusPainted(false);
                btnAdd.setBorderPainted(false);
                btnAdd.setCursor(new Cursor(Cursor.HAND_CURSOR));
                btnAdd.setBorder(new EmptyBorder(4, 8, 4, 8));
                btnAdd.addActionListener(e -> handleSendFriendRequest(user, btnAdd));
                actionRow.add(btnAdd);
            }

            bodyBox.add(actionRow);
            add(bodyBox, BorderLayout.CENTER);
        }
    }
}
