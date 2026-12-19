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
 * Tab 4: Danh sách lời mời kết bạn chờ duyệt (RequestsTabPanel — U7a–b).
 *
 * <p>Tải các lời mời kết bạn đang chờ từ bảng {@code friend_requests} qua {@link SocialDAO},
 * hỗ trợ lọc theo tên (không dấu) và thao tác Đồng ý (thêm {@code friendships} chuẩn
 * {@code user_id_1 < user_id_2} + bắn {@code FRIEND_EVENT}) / Từ chối.
 */
public class RequestsTabPanel extends JPanel {

    private static final String FILTER_PLACEHOLDER = "Lọc lời mời theo tên...";

    private final UserSidebar sidebar;
    private final SocialDAO socialDAO = new SocialDAO();
    private final JPanel listContainer;
    private final List<ChatDataModels.FriendRequest> requests = new ArrayList<>();
    private final List<RequestItemPanel> itemPanels = new ArrayList<>();
    private final JLabel lblCount;
    private final JTextField txtFilterRequests;
    private final AtomicLong loadSequence = new AtomicLong(0);
    private String currentFilterQuery = "";

    public RequestsTabPanel(UserSidebar sidebar) {
        this.sidebar = sidebar;
        setLayout(new BorderLayout());
        setBackground(UserUITheme.COLOR_CARD_BACKGROUND);

        // Sub-header đếm số lượng & ô lọc theo tên (U7a)
        JPanel subHeader = new JPanel();
        subHeader.setLayout(new BoxLayout(subHeader, BoxLayout.Y_AXIS));
        subHeader.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
        subHeader.setBorder(new EmptyBorder(10, 14, 8, 14));

        JPanel titleRow = new JPanel(new BorderLayout());
        titleRow.setOpaque(false);
        titleRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        lblCount = new JLabel("Lời mời kết bạn chờ duyệt (0)");
        lblCount.setFont(UserUITheme.FONT_BODY_BOLD);
        lblCount.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
        titleRow.add(lblCount, BorderLayout.WEST);
        subHeader.add(titleRow);
        subHeader.add(Box.createVerticalStrut(6));

        txtFilterRequests = UserUITheme.createTextField(FILTER_PLACEHOLDER);
        txtFilterRequests.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        txtFilterRequests.setAlignmentX(Component.LEFT_ALIGNMENT);
        txtFilterRequests.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) { filter(txtFilterRequests.getText()); }
            @Override
            public void removeUpdate(DocumentEvent e) { filter(txtFilterRequests.getText()); }
            @Override
            public void changedUpdate(DocumentEvent e) { filter(txtFilterRequests.getText()); }
        });
        subHeader.add(txtFilterRequests);

        add(subHeader, BorderLayout.NORTH);

        // List container bọc trong wrapper Scrollable (bám sát chiều rộng viewport & dồn lên trên)
        listContainer = new JPanel();
        listContainer.setLayout(new BoxLayout(listContainer, BoxLayout.Y_AXIS));
        listContainer.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);

        renderList();

        JPanel listWrapper = new ScrollableListWrapper(listContainer);
        JScrollPane scrollPane = new JScrollPane(listWrapper);
        scrollPane.setBorder(null);
        scrollPane.getViewport().setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
        scrollPane.getVerticalScrollBar().setUnitIncrement(14);
        scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        add(scrollPane, BorderLayout.CENTER);
    }

    /**
     * Tải lại danh sách lời mời kết bạn đang chờ từ PostgreSQL trên SwingWorker.
     */
    public void reloadFromDatabase() {
        long currentUserId = UserSession.getInstance().getCurrentUserId();
        if (currentUserId <= 0) {
            requests.clear();
            renderList();
            return;
        }

        final long seq = loadSequence.incrementAndGet();
        SwingWorker<List<ChatDataModels.FriendRequest>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<ChatDataModels.FriendRequest> doInBackground() throws Exception {
                return socialDAO.getPendingRequests(currentUserId, "");
            }

            @Override
            protected void done() {
                if (seq != loadSequence.get()) {
                    return;
                }
                try {
                    List<ChatDataModels.FriendRequest> loaded = get();
                    requests.clear();
                    requests.addAll(loaded);
                    renderList();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    String detail = (cause != null && cause.getMessage() != null)
                            ? cause.getMessage()
                            : "Không thể tải danh sách lời mời kết bạn.";
                    showEmptyMessage("Lỗi tải lời mời: " + detail);
                }
            }
        };
        worker.execute();
    }

    private void renderList() {
        listContainer.removeAll();
        itemPanels.clear();

        if (requests.isEmpty()) {
            showEmptyMessage("Không có lời mời kết bạn nào.");
        } else {
            for (ChatDataModels.FriendRequest req : requests) {
                RequestItemPanel item = new RequestItemPanel(req);
                itemPanels.add(item);
            }
            applyFilterToContainer(currentFilterQuery);
        }

        lblCount.setText("Lời mời kết bạn chờ duyệt (" + requests.size() + ")");
        if (sidebar != null) {
            sidebar.updateRequestsBadge(requests.size());
        }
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

    /**
     * Lọc danh sách yêu cầu kết bạn theo tên hoặc username (không dấu — U7a).
     */
    public void filter(String query) {
        String q = query != null ? query.trim() : "";
        if (q.equalsIgnoreCase(FILTER_PLACEHOLDER)) {
            q = "";
        }
        this.currentFilterQuery = q;
        if (requests.isEmpty()) {
            return;
        }
        applyFilterToContainer(q);
    }

    private void applyFilterToContainer(String query) {
        listContainer.removeAll();
        String normQuery = normalizeVietnamese(query);

        boolean any = false;
        for (RequestItemPanel item : itemPanels) {
            String fullName = normalizeVietnamese(item.req.getFullName());
            String username = normalizeVietnamese(item.req.getUsername());
            if (normQuery.isEmpty() || fullName.contains(normQuery) || username.contains(normQuery)) {
                listContainer.add(item);
                any = true;
            }
        }

        if (!any && !requests.isEmpty()) {
            JPanel empty = new JPanel(new GridBagLayout());
            empty.setOpaque(false);
            empty.setBorder(new EmptyBorder(24, 16, 24, 16));
            JLabel lblEmpty = new JLabel("Không tìm thấy lời mời phù hợp.");
            lblEmpty.setFont(UserUITheme.FONT_BODY);
            lblEmpty.setForeground(UserUITheme.COLOR_TEXT_MUTED);
            empty.add(lblEmpty);
            listContainer.add(empty);
        }

        listContainer.revalidate();
        listContainer.repaint();
    }

    private void handleAccept(ChatDataModels.FriendRequest req, JButton btnAccept, JButton btnDecline) {
        long currentUserId = UserSession.getInstance().getCurrentUserId();
        if (currentUserId <= 0 || req.getRequestId() <= 0) {
            return;
        }

        btnAccept.setEnabled(false);
        btnDecline.setEnabled(false);

        ChatClient client = UserSession.getInstance().getChatClient();
        Set<Long> onlineSnapshot = client != null ? client.getOnlineUserIds() : Collections.emptySet();

        SwingWorker<ChatDataModels.Friend, Void> worker = new SwingWorker<>() {
            @Override
            protected ChatDataModels.Friend doInBackground() throws Exception {
                ChatDataModels.Friend newFriend = socialDAO.acceptFriendRequest(req.getRequestId(), currentUserId, onlineSnapshot);
                // Bắn sự kiện FRIEND_EVENT realtime cho người gửi lời mời trên luồng nền
                ChatClient activeClient = UserSession.getInstance().getChatClient();
                if (activeClient != null && activeClient.isConnected() && req.getSenderId() > 0) {
                    activeClient.sendFriendEvent(req.getSenderId(), SocketProtocol.FriendAction.REQUEST_ACCEPTED);
                }
                return newFriend;
            }

            @Override
            protected void done() {
                try {
                    ChatDataModels.Friend newFriend = get();
                    requests.remove(req);
                    renderList();

                    if (sidebar != null) {
                        if (sidebar.getFriendsPanel() != null) {
                            sidebar.getFriendsPanel().addFriend(newFriend);
                            sidebar.getFriendsPanel().reloadFromDatabase();
                        }
                        if (sidebar.getSearchPanel() != null) {
                            sidebar.getSearchPanel().refreshSearch();
                        }
                    }

                    JOptionPane.showMessageDialog(
                            RequestsTabPanel.this,
                            "Đã chấp nhận kết bạn với " + req.getFullName() + " (@" + req.getUsername() + ")!",
                            "Thành công",
                            JOptionPane.INFORMATION_MESSAGE
                    );
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    btnAccept.setEnabled(true);
                    btnDecline.setEnabled(true);
                } catch (ExecutionException ex) {
                    btnAccept.setEnabled(true);
                    btnDecline.setEnabled(true);
                    Throwable cause = ex.getCause();
                    JOptionPane.showMessageDialog(
                            RequestsTabPanel.this,
                            "Không thể chấp nhận lời mời:\n" + (cause != null ? cause.getMessage() : ex.getMessage()),
                            "Lỗi hệ thống",
                            JOptionPane.ERROR_MESSAGE
                    );
                    reloadFromDatabase();
                }
            }
        };
        worker.execute();
    }

    private void handleReject(ChatDataModels.FriendRequest req, JButton btnAccept, JButton btnDecline) {
        long currentUserId = UserSession.getInstance().getCurrentUserId();
        if (currentUserId <= 0 || req.getRequestId() <= 0) {
            return;
        }

        btnAccept.setEnabled(false);
        btnDecline.setEnabled(false);

        SwingWorker<Boolean, Void> worker = new SwingWorker<>() {
            @Override
            protected Boolean doInBackground() throws Exception {
                boolean rejected = socialDAO.rejectFriendRequest(req.getRequestId(), currentUserId);
                ChatClient activeClient = UserSession.getInstance().getChatClient();
                if (activeClient != null && activeClient.isConnected() && req.getSenderId() > 0) {
                    activeClient.sendFriendEvent(req.getSenderId(), SocketProtocol.FriendAction.REQUEST_REJECTED);
                }
                return rejected;
            }

            @Override
            protected void done() {
                try {
                    get();
                    requests.remove(req);
                    renderList();

                    if (sidebar != null && sidebar.getSearchPanel() != null) {
                        sidebar.getSearchPanel().refreshSearch();
                    }

                    JOptionPane.showMessageDialog(
                            RequestsTabPanel.this,
                            "Đã từ chối lời mời kết bạn từ @" + req.getUsername(),
                            "Đã từ chối",
                            JOptionPane.INFORMATION_MESSAGE
                    );
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    btnAccept.setEnabled(true);
                    btnDecline.setEnabled(true);
                } catch (ExecutionException ex) {
                    btnAccept.setEnabled(true);
                    btnDecline.setEnabled(true);
                    Throwable cause = ex.getCause();
                    JOptionPane.showMessageDialog(
                            RequestsTabPanel.this,
                            "Không thể từ chối lời mời:\n" + (cause != null ? cause.getMessage() : ex.getMessage()),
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
     * Wrapper đặt danh sách lời mời ở BorderLayout.NORTH và luôn khớp chiều rộng viewport
     * để nội dung card tự động xuống dòng theo chiều rộng sidebar, không bị tràn hoặc cắt chữ.
     */
    private static class ScrollableListWrapper extends JPanel implements Scrollable {
        ScrollableListWrapper(JComponent content) {
            super(new BorderLayout());
            setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
            add(content, BorderLayout.NORTH);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 14;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(14, visibleRect.height - 14);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    /**
     * JTextArea tự động wrap text và cập nhật lại chiều cao card khi chiều rộng thay đổi.
     */
    private static class WrappingNoteArea extends JTextArea {
        private int lastWidth = -1;

        WrappingNoteArea(String text) {
            super(text);
            setFont(UserUITheme.FONT_SMALL);
            setForeground(new Color(80, 95, 115));
            setOpaque(false);
            setEditable(false);
            setFocusable(false);
            setLineWrap(true);
            setWrapStyleWord(true);
            setBorder(null);
            setColumns(1);
            setSize(new Dimension(200, Short.MAX_VALUE));
        }

        @Override
        public void setBounds(int x, int y, int width, int height) {
            super.setBounds(x, y, width, height);
            if (width > 0 && width != lastWidth) {
                lastWidth = width;
                Container parent = getParent();
                if (parent != null) {
                    SwingUtilities.invokeLater(() -> {
                        revalidate();
                        Container grand = parent.getParent();
                        if (grand != null) {
                            grand.revalidate();
                        }
                    });
                }
            }
        }
    }

    /**
     * Từng dòng yêu cầu kết bạn
     */
    private class RequestItemPanel extends JPanel {
        private final ChatDataModels.FriendRequest req;

        public RequestItemPanel(ChatDataModels.FriendRequest req) {
            this.req = req;
            setLayout(new BorderLayout(10, 0));
            setOpaque(true);
            setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setBorder(new CompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(240, 243, 248)),
                    new EmptyBorder(10, 12, 10, 12)
            ));

            // Left: Avatar căn thẳng mép trên
            JPanel avatarWrapper = new JPanel(new BorderLayout());
            avatarWrapper.setOpaque(false);
            avatarWrapper.setBorder(new EmptyBorder(2, 0, 0, 0));
            AvatarComponent avt = new AvatarComponent(req.getFullName(), 42, req.getAvatarColor(), false, null);
            avatarWrapper.add(avt, BorderLayout.NORTH);
            add(avatarWrapper, BorderLayout.WEST);

            // Center: Thông tin & Lời nhắn dùng GridBagLayout để căn lề trái tuyệt đối, không dư khoảng trống dọc
            JPanel centerBox = new JPanel(new GridBagLayout());
            centerBox.setOpaque(false);

            GridBagConstraints gbc = new GridBagConstraints();
            gbc.gridx = 0;
            gbc.weightx = 1.0;
            gbc.fill = GridBagConstraints.HORIZONTAL;
            gbc.anchor = GridBagConstraints.NORTHWEST;

            // Hàng 1: Tên người gửi (trái) + Thời gian (phải)
            JPanel nameRow = new JPanel(new BorderLayout(6, 0));
            nameRow.setOpaque(false);

            JLabel lblName = new JLabel(req.getFullName());
            lblName.setFont(UserUITheme.FONT_BODY_BOLD);
            lblName.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
            nameRow.add(lblName, BorderLayout.CENTER);

            String timeAgo = req.getTimeAgo() != null ? req.getTimeAgo() : "";
            JLabel lblTime = new JLabel(timeAgo);
            lblTime.setFont(UserUITheme.FONT_TIMESTAMP);
            lblTime.setForeground(UserUITheme.COLOR_TEXT_MUTED);
            nameRow.add(lblTime, BorderLayout.EAST);

            gbc.gridy = 0;
            gbc.insets = new Insets(0, 0, 2, 0);
            centerBox.add(nameRow, gbc);

            // Hàng 2: @username
            JLabel lblUser = new JLabel("@" + req.getUsername());
            lblUser.setFont(UserUITheme.FONT_SMALL);
            lblUser.setForeground(UserUITheme.COLOR_TEXT_SECONDARY);
            gbc.gridy = 1;
            gbc.insets = new Insets(0, 0, 4, 0);
            centerBox.add(lblUser, gbc);

            // Hàng 3: Lời nhắn kết bạn (tự động xuống dòng theo chiều rộng sidebar)
            String noteText = (req.getNote() != null && !req.getNote().trim().isEmpty())
                    ? req.getNote().trim()
                    : "Muốn kết bạn với bạn";
            WrappingNoteArea txtNote = new WrappingNoteArea(noteText);
            gbc.gridy = 2;
            gbc.insets = new Insets(0, 0, 8, 0);
            centerBox.add(txtNote, gbc);

            // Hàng 4: 2 nút Đồng ý & Từ chối căn thẳng lề trái với phần nội dung phía trên
            JPanel btnRow = new JPanel();
            btnRow.setLayout(new BoxLayout(btnRow, BoxLayout.X_AXIS));
            btnRow.setOpaque(false);

            JButton btnAccept = new JButton("Đồng ý");
            btnAccept.setFont(UserUITheme.FONT_SMALL_BOLD);
            btnAccept.setForeground(Color.WHITE);
            btnAccept.setBackground(UserUITheme.COLOR_STATUS_ONLINE);
            btnAccept.setFocusPainted(false);
            btnAccept.setBorderPainted(false);
            btnAccept.setCursor(new Cursor(Cursor.HAND_CURSOR));
            btnAccept.setBorder(new EmptyBorder(5, 14, 5, 14));

            JButton btnDecline = new JButton("Từ chối");
            btnDecline.setFont(UserUITheme.FONT_SMALL_BOLD);
            btnDecline.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
            btnDecline.setBackground(new Color(240, 242, 245));
            btnDecline.setFocusPainted(false);
            btnDecline.setBorderPainted(false);
            btnDecline.setCursor(new Cursor(Cursor.HAND_CURSOR));
            btnDecline.setBorder(new EmptyBorder(5, 14, 5, 14));

            btnAccept.addActionListener(e -> handleAccept(req, btnAccept, btnDecline));
            btnDecline.addActionListener(e -> handleReject(req, btnAccept, btnDecline));

            btnRow.add(btnAccept);
            btnRow.add(Box.createHorizontalStrut(8));
            btnRow.add(btnDecline);
            btnRow.add(Box.createHorizontalGlue());

            gbc.gridy = 3;
            gbc.insets = new Insets(0, 0, 0, 0);
            centerBox.add(btnRow, gbc);

            add(centerBox, BorderLayout.CENTER);
        }

        @Override
        public Dimension getMaximumSize() {
            Dimension pref = getPreferredSize();
            return new Dimension(Integer.MAX_VALUE, pref.height);
        }
    }
}
