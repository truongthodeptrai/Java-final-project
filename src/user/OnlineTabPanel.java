package user;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;

/**
 * Tab 3: Danh sách bạn bè đang online (OnlineTabPanel — U8).
 *
 * <p>Đồng bộ thời gian thực từ danh sách bạn bè và trạng thái hiện diện {@code ChatClient},
 * hỗ trợ lọc theo tên (không dấu), nút <b>Nhắn tin</b> mở ngay hội thoại 1-1
 * và nút <b>+ Nhóm</b> mở {@link CreateGroupDialog} chọn sẵn người bạn đó.
 */
public class OnlineTabPanel extends JPanel {

    private static final String FILTER_PLACEHOLDER = "Lọc bạn online...";

    private final UserSidebar sidebar;
    private final JPanel listContainer;
    private final List<ChatDataModels.Friend> onlineFriends = new ArrayList<>();
    private final List<OnlineItemPanel> itemPanels = new ArrayList<>();
    private final JLabel lblCount;
    private final JTextField txtFilterOnline;
    private String currentFilterQuery = "";

    public OnlineTabPanel(UserSidebar sidebar) {
        this.sidebar = sidebar;
        setLayout(new BorderLayout());
        setBackground(UserUITheme.COLOR_CARD_BACKGROUND);

        // Sub-header
        JPanel subHeader = new JPanel();
        subHeader.setLayout(new BoxLayout(subHeader, BoxLayout.Y_AXIS));
        subHeader.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
        subHeader.setBorder(new EmptyBorder(10, 14, 8, 14));

        JPanel titleRow = new JPanel(new BorderLayout());
        titleRow.setOpaque(false);

        lblCount = new JLabel("Đang hoạt động (0)");
        lblCount.setFont(UserUITheme.FONT_BODY_BOLD);
        lblCount.setForeground(UserUITheme.COLOR_STATUS_ONLINE);
        titleRow.add(lblCount, BorderLayout.WEST);

        JButton btnCreateGroup = new JButton("+ Tạo nhóm");
        btnCreateGroup.setFont(UserUITheme.FONT_SMALL_BOLD);
        btnCreateGroup.setForeground(UserUITheme.COLOR_PRIMARY);
        btnCreateGroup.setBackground(new Color(235, 243, 255));
        btnCreateGroup.setFocusPainted(false);
        btnCreateGroup.setBorderPainted(false);
        btnCreateGroup.setCursor(new Cursor(Cursor.HAND_CURSOR));
        btnCreateGroup.setBorder(new EmptyBorder(4, 10, 4, 10));
        btnCreateGroup.addActionListener(e -> {
            if (sidebar != null) sidebar.notifyCreateGroupRequested();
        });
        titleRow.add(btnCreateGroup, BorderLayout.EAST);
        subHeader.add(titleRow);
        subHeader.add(Box.createVerticalStrut(6));

        txtFilterOnline = UserUITheme.createTextField(FILTER_PLACEHOLDER);
        txtFilterOnline.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        txtFilterOnline.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) { filter(txtFilterOnline.getText()); }
            @Override
            public void removeUpdate(DocumentEvent e) { filter(txtFilterOnline.getText()); }
            @Override
            public void changedUpdate(DocumentEvent e) { filter(txtFilterOnline.getText()); }
        });
        subHeader.add(txtFilterOnline);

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
     * Đồng bộ danh sách bạn bè đang online từ {@link FriendsTabPanel} theo dữ liệu realtime của {@code ChatClient}.
     */
    public void syncFromFriends(List<ChatDataModels.Friend> allFriends) {
        onlineFriends.clear();
        if (allFriends != null) {
            for (ChatDataModels.Friend f : allFriends) {
                if (f != null && f.isOnline()) {
                    onlineFriends.add(f);
                }
            }
        }
        renderList();
    }

    private void renderList() {
        listContainer.removeAll();
        itemPanels.clear();

        if (onlineFriends.isEmpty()) {
            JPanel emptyPanel = new JPanel(new GridBagLayout());
            emptyPanel.setOpaque(false);
            emptyPanel.setBorder(new EmptyBorder(24, 16, 24, 16));
            JLabel lblEmpty = new JLabel("Hiện chưa có bạn bè nào đang trực tuyến.");
            lblEmpty.setFont(UserUITheme.FONT_BODY);
            lblEmpty.setForeground(UserUITheme.COLOR_TEXT_MUTED);
            emptyPanel.add(lblEmpty);
            listContainer.add(emptyPanel);
        } else {
            for (ChatDataModels.Friend f : onlineFriends) {
                OnlineItemPanel item = new OnlineItemPanel(f);
                itemPanels.add(item);
            }
            applyFilterToContainer(currentFilterQuery);
        }

        lblCount.setText("Đang hoạt động (" + onlineFriends.size() + ")");
        if (sidebar != null) {
            sidebar.updateOnlineBadge(onlineFriends.size());
        }
        listContainer.revalidate();
        listContainer.repaint();
    }

    public void filter(String query) {
        String q = query != null ? query.trim() : "";
        if (q.equalsIgnoreCase(FILTER_PLACEHOLDER)) {
            q = "";
        }
        this.currentFilterQuery = q;
        if (onlineFriends.isEmpty()) {
            return;
        }
        applyFilterToContainer(q);
    }

    private void applyFilterToContainer(String query) {
        listContainer.removeAll();
        String normQuery = normalizeVietnamese(query);

        boolean any = false;
        for (OnlineItemPanel item : itemPanels) {
            String fullName = normalizeVietnamese(item.friend.getFullName());
            String username = normalizeVietnamese(item.friend.getUsername());
            if (normQuery.isEmpty() || fullName.contains(normQuery) || username.contains(normQuery)) {
                listContainer.add(item);
                any = true;
            }
        }

        if (!any && !onlineFriends.isEmpty()) {
            JPanel emptyPanel = new JPanel(new GridBagLayout());
            emptyPanel.setOpaque(false);
            emptyPanel.setBorder(new EmptyBorder(24, 16, 24, 16));
            JLabel lblEmpty = new JLabel("Không tìm thấy bạn online phù hợp.");
            lblEmpty.setFont(UserUITheme.FONT_BODY);
            lblEmpty.setForeground(UserUITheme.COLOR_TEXT_MUTED);
            emptyPanel.add(lblEmpty);
            listContainer.add(emptyPanel);
        }

        listContainer.revalidate();
        listContainer.repaint();
    }

    public void removeOnline(String usernameOrFullName) {
        if (usernameOrFullName == null) return;
        String target = usernameOrFullName.trim().replaceFirst("^@", "");
        onlineFriends.removeIf(f -> f.getUsername().equalsIgnoreCase(target)
                || f.getFullName().equalsIgnoreCase(target));
        renderList();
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
     * Từng dòng bạn online
     */
    private class OnlineItemPanel extends JPanel {
        private final ChatDataModels.Friend friend;

        public OnlineItemPanel(ChatDataModels.Friend friend) {
            this.friend = friend;
            setLayout(new BorderLayout(10, 0));
            setOpaque(true);
            setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 66));
            setBorder(new CompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(240, 243, 248)),
                    new EmptyBorder(10, 14, 10, 14)
            ));

            // Left: Avatar có chấm xanh
            AvatarComponent avt = new AvatarComponent(friend.getFullName(), 42, friend.getAvatarColor(), false, true);
            add(avt, BorderLayout.WEST);

            // Center: Họ tên và username
            JPanel centerBox = new JPanel(new GridLayout(2, 1, 0, 2));
            centerBox.setOpaque(false);

            JLabel lblName = new JLabel(friend.getFullName());
            lblName.setFont(UserUITheme.FONT_BODY_BOLD);
            lblName.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);

            JLabel lblSub = new JLabel("● Trực tuyến (@" + friend.getUsername() + ")");
            lblSub.setFont(UserUITheme.FONT_SMALL);
            lblSub.setForeground(UserUITheme.COLOR_STATUS_ONLINE);

            centerBox.add(lblName);
            centerBox.add(lblSub);
            add(centerBox, BorderLayout.CENTER);

            // Right: Nút "Nhắn tin" và "+ Nhóm"
            JPanel btnBox = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
            btnBox.setOpaque(false);

            JButton btnChatNow = new JButton("Nhắn tin");
            btnChatNow.setFont(UserUITheme.FONT_SMALL_BOLD);
            btnChatNow.setForeground(Color.WHITE);
            btnChatNow.setBackground(UserUITheme.COLOR_PRIMARY);
            btnChatNow.setFocusPainted(false);
            btnChatNow.setBorderPainted(false);
            btnChatNow.setCursor(new Cursor(Cursor.HAND_CURSOR));
            btnChatNow.setBorder(new EmptyBorder(5, 10, 5, 10));
            btnChatNow.setToolTipText("Mở hội thoại 1-1 với " + friend.getFullName());
            btnChatNow.addActionListener(e -> {
                if (sidebar != null) sidebar.startChatWithFriend(friend);
            });

            JButton btnAddToGroup = new JButton("+ Nhóm");
            btnAddToGroup.setFont(UserUITheme.FONT_SMALL);
            btnAddToGroup.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
            btnAddToGroup.setBackground(new Color(245, 247, 250));
            btnAddToGroup.setFocusPainted(false);
            btnAddToGroup.setBorderPainted(false);
            btnAddToGroup.setCursor(new Cursor(Cursor.HAND_CURSOR));
            btnAddToGroup.setBorder(new EmptyBorder(5, 8, 5, 8));
            btnAddToGroup.setToolTipText("Tạo nhóm chat mới có sẵn " + friend.getFullName());
            btnAddToGroup.addActionListener(e -> {
                if (sidebar != null) {
                    sidebar.notifyCreateGroupWithUserRequested(friend.getUsername(), friend.getFullName());
                }
            });

            btnBox.add(btnChatNow);
            btnBox.add(btnAddToGroup);
            add(btnBox, BorderLayout.EAST);
        }
    }
}
