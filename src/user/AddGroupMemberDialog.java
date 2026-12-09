package user;

import user.dao.GroupDAO;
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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutionException;

/**
 * Hộp thoại Thêm thành viên mới vào nhóm chat (AddGroupMemberDialog — U12c).
 * Hiển thị danh sách bạn bè chưa có trong nhóm, hỗ trợ tìm kiếm không dấu,
 * thêm nhanh theo {@code @username} và chọn nhiều thành viên cùng lúc.
 */
public class AddGroupMemberDialog extends JDialog {

    private static final String SEARCH_PLACEHOLDER = "Tìm theo tên hoặc nhập @username...";

    public interface OnMembersAddedListener {
        void onMembersAdded(List<String> newMemberNames);
    }

    private final GroupDAO groupDAO = new GroupDAO();
    private final List<String> availableFriends;
    private final Set<String> excludedLowerUsernames;
    private final OnMembersAddedListener listener;

    private JTextField txtSearch;
    private JButton btnLookupUser;
    private JPanel listPanel;
    private final List<FriendItemRow> itemRows = new ArrayList<>();
    private JLabel lblSelectedCount;
    private JLabel lblStatus;
    private JButton btnAdd;
    private JButton btnCancel;

    public AddGroupMemberDialog(Window parent, List<String> availableFriends, OnMembersAddedListener listener) {
        this(parent, availableFriends, Collections.emptySet(), listener);
    }

    public AddGroupMemberDialog(Window parent,
                                List<String> availableFriends,
                                Set<String> existingMemberUsernames,
                                OnMembersAddedListener listener) {
        super(parent, "Thêm thành viên vào nhóm", ModalityType.APPLICATION_MODAL);
        this.availableFriends = availableFriends != null ? new ArrayList<>(availableFriends) : new ArrayList<>();
        this.excludedLowerUsernames = new HashSet<>();
        if (existingMemberUsernames != null) {
            for (String u : existingMemberUsernames) {
                if (u != null && !u.isBlank()) {
                    this.excludedLowerUsernames.add(u.trim().replaceFirst("^@", "").toLowerCase(Locale.ROOT));
                }
            }
        }
        this.listener = listener;

        initComponents();
    }

    private void initComponents() {
        setSize(480, 560);
        setResizable(false);
        setLocationRelativeTo(getParent());
        setLayout(new BorderLayout());

        UserUITheme.applyGlobalTheme();
        getContentPane().setBackground(UserUITheme.COLOR_BACKGROUND);

        // 1. Header
        JPanel headerPanel = new JPanel(new BorderLayout());
        headerPanel.setBackground(UserUITheme.COLOR_SIDEBAR);
        headerPanel.setBorder(new EmptyBorder(16, 20, 16, 20));

        JLabel lblTitle = new JLabel("Thêm thành viên vào nhóm");
        lblTitle.setFont(UserUITheme.FONT_TITLE_SMALL);
        lblTitle.setForeground(Color.WHITE);

        JLabel lblSub = new JLabel("Chọn bạn bè từ danh bạ hoặc thêm nhanh bằng @username");
        lblSub.setFont(UserUITheme.FONT_SMALL);
        lblSub.setForeground(new Color(185, 205, 230));

        JPanel titleBox = new JPanel(new GridLayout(2, 1, 0, 3));
        titleBox.setOpaque(false);
        titleBox.add(lblTitle);
        titleBox.add(lblSub);
        headerPanel.add(titleBox, BorderLayout.CENTER);

        add(headerPanel, BorderLayout.NORTH);

        // 2. Body
        JPanel bodyPanel = new JPanel();
        bodyPanel.setLayout(new BoxLayout(bodyPanel, BoxLayout.Y_AXIS));
        bodyPanel.setOpaque(false);
        bodyPanel.setBorder(new EmptyBorder(14, 20, 10, 20));

        // Thanh tìm kiếm bạn bè + nút thêm nhanh @username
        JPanel searchRow = new JPanel(new BorderLayout(8, 0));
        searchRow.setOpaque(false);
        searchRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));

        txtSearch = UserUITheme.createTextField(SEARCH_PLACEHOLDER);
        txtSearch.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { filterList(); }
            @Override public void removeUpdate(DocumentEvent e) { filterList(); }
            @Override public void changedUpdate(DocumentEvent e) { filterList(); }
        });
        txtSearch.addActionListener(e -> lookupAndAddUsername());
        searchRow.add(txtSearch, BorderLayout.CENTER);

        btnLookupUser = new JButton("+ Thêm @user");
        btnLookupUser.setFont(UserUITheme.FONT_SMALL_BOLD);
        btnLookupUser.setForeground(UserUITheme.COLOR_PRIMARY);
        btnLookupUser.setBackground(new Color(235, 243, 255));
        btnLookupUser.setFocusPainted(false);
        btnLookupUser.setBorderPainted(false);
        btnLookupUser.setCursor(new Cursor(Cursor.HAND_CURSOR));
        btnLookupUser.setBorder(new EmptyBorder(6, 10, 6, 10));
        btnLookupUser.setVisible(UserSession.getInstance().isLoggedIn());
        btnLookupUser.addActionListener(e -> lookupAndAddUsername());
        searchRow.add(btnLookupUser, BorderLayout.EAST);

        bodyPanel.add(searchRow);
        bodyPanel.add(Box.createVerticalStrut(10));

        // Thanh công cụ chọn nhanh
        JPanel toolsRow = new JPanel(new BorderLayout());
        toolsRow.setOpaque(false);
        toolsRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 26));

        lblSelectedCount = new JLabel("Đã chọn: 0 người");
        lblSelectedCount.setFont(UserUITheme.FONT_SMALL_BOLD);
        lblSelectedCount.setForeground(UserUITheme.COLOR_PRIMARY);
        toolsRow.add(lblSelectedCount, BorderLayout.WEST);

        JPanel selectActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        selectActions.setOpaque(false);

        JButton btnSelectAll = new JButton("Chọn tất cả");
        styleMiniLink(btnSelectAll);
        btnSelectAll.addActionListener(e -> setAllSelected(true));

        JButton btnDeselect = new JButton("Bỏ chọn");
        styleMiniLink(btnDeselect);
        btnDeselect.addActionListener(e -> setAllSelected(false));

        selectActions.add(btnSelectAll);
        selectActions.add(new JLabel("•"));
        selectActions.add(btnDeselect);
        toolsRow.add(selectActions, BorderLayout.EAST);

        bodyPanel.add(toolsRow);
        bodyPanel.add(Box.createVerticalStrut(8));

        // Danh sách bạn bè có Checkbox
        listPanel = new JPanel();
        listPanel.setLayout(new BoxLayout(listPanel, BoxLayout.Y_AXIS));
        listPanel.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);

        if (availableFriends.isEmpty()) {
            JPanel emptyPanel = new JPanel(new GridBagLayout());
            emptyPanel.setOpaque(false);
            emptyPanel.setBorder(new EmptyBorder(30, 10, 30, 10));
            JLabel lblEmpty = new JLabel("Tất cả bạn bè đã có trong nhóm (có thể nhập @username ở trên để thêm).");
            lblEmpty.setFont(UserUITheme.FONT_SMALL);
            lblEmpty.setForeground(UserUITheme.COLOR_TEXT_MUTED);
            emptyPanel.add(lblEmpty);
            listPanel.add(emptyPanel);
        } else {
            for (String friend : availableFriends) {
                FriendItemRow row = new FriendItemRow(friend);
                itemRows.add(row);
                listPanel.add(row);
            }
        }

        JScrollPane scrollPane = new JScrollPane(listPanel);
        scrollPane.setBorder(BorderFactory.createLineBorder(UserUITheme.COLOR_BORDER));
        scrollPane.setPreferredSize(new Dimension(430, 245));
        scrollPane.setMaximumSize(new Dimension(Integer.MAX_VALUE, 245));
        scrollPane.getVerticalScrollBar().setUnitIncrement(12);
        bodyPanel.add(scrollPane);
        bodyPanel.add(Box.createVerticalStrut(8));

        lblStatus = new JLabel(" ");
        lblStatus.setFont(UserUITheme.FONT_SMALL_BOLD);
        lblStatus.setForeground(UserUITheme.COLOR_DANGER);
        lblStatus.setAlignmentX(Component.LEFT_ALIGNMENT);
        bodyPanel.add(lblStatus);

        add(bodyPanel, BorderLayout.CENTER);

        // 3. Footer Buttons
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 12));
        footer.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
        footer.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UserUITheme.COLOR_BORDER));

        btnCancel = UserUITheme.createSecondaryButton("Hủy");
        btnCancel.addActionListener(e -> dispose());

        btnAdd = UserUITheme.createPrimaryButton("Thêm vào nhóm");
        btnAdd.addActionListener(e -> handleAddMembers());

        footer.add(btnCancel);
        footer.add(btnAdd);
        add(footer, BorderLayout.SOUTH);
    }

    private void lookupAndAddUsername() {
        if (!UserSession.getInstance().isLoggedIn()) {
            return;
        }
        String raw = txtSearch.getText().trim();
        if (raw.isEmpty() || raw.equals(SEARCH_PLACEHOLDER)) {
            lblStatus.setText("⚠️ Nhập @username để tìm người dùng cần thêm.");
            txtSearch.requestFocus();
            return;
        }
        String candidate = raw.replaceFirst("^@", "").trim();
        if (candidate.isEmpty()) {
            return;
        }
        if (excludedLowerUsernames.contains(candidate.toLowerCase(Locale.ROOT))) {
            lblStatus.setText("⚠️ Người dùng @" + candidate + " đã có trong nhóm này.");
            return;
        }

        for (FriendItemRow row : itemRows) {
            String extracted = GroupDAO.extractUsername(row.friendName);
            if (extracted != null && extracted.equalsIgnoreCase(candidate)) {
                row.setSelected(true);
                row.setVisible(true);
                txtSearch.setText("");
                filterList();
                updateCount();
                lblStatus.setText(" ");
                return;
            }
        }

        long currentUserId = UserSession.getInstance().getCurrentUserId();
        btnLookupUser.setEnabled(false);
        lblStatus.setText(" ");

        SwingWorker<GroupDAO.MemberKeyTarget, Void> worker = new SwingWorker<>() {
            @Override
            protected GroupDAO.MemberKeyTarget doInBackground() throws Exception {
                return groupDAO.findSelectableUserByUsername(currentUserId, candidate);
            }

            @Override
            protected void done() {
                btnLookupUser.setEnabled(true);
                try {
                    GroupDAO.MemberKeyTarget found = get();
                    if (found == null) {
                        lblStatus.setText("⚠️ Không tìm thấy tài khoản @" + candidate + " hợp lệ.");
                        return;
                    }
                    if (excludedLowerUsernames.contains(found.getUsername().toLowerCase(Locale.ROOT))) {
                        lblStatus.setText("⚠️ Người dùng @" + found.getUsername() + " đã là thành viên của nhóm.");
                        return;
                    }
                    if (itemRows.isEmpty()) {
                        listPanel.removeAll();
                    }
                    String entry = found.getDisplayName() + " (@" + found.getUsername() + ")";
                    FriendItemRow newRow = new FriendItemRow(entry);
                    newRow.setSelected(true);
                    itemRows.add(0, newRow);
                    listPanel.add(newRow, 0);
                    txtSearch.setText("");
                    filterList();
                    listPanel.revalidate();
                    listPanel.repaint();
                    updateCount();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    lblStatus.setText("⚠️ Lỗi tìm kiếm: " + (cause != null ? cause.getMessage() : ex.getMessage()));
                }
            }
        };
        worker.execute();
    }

    private void styleMiniLink(JButton btn) {
        btn.setFont(UserUITheme.FONT_SMALL);
        btn.setForeground(UserUITheme.COLOR_PRIMARY);
        btn.setBorderPainted(false);
        btn.setContentAreaFilled(false);
        btn.setFocusPainted(false);
        btn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        btn.setBorder(new EmptyBorder(0, 2, 0, 2));
    }

    private void setAllSelected(boolean selected) {
        for (FriendItemRow row : itemRows) {
            if (row.isVisible()) {
                row.setSelected(selected);
            }
        }
        updateCount();
    }

    private void filterList() {
        String keyword = txtSearch.getText().trim();
        if (keyword.equals(SEARCH_PLACEHOLDER)) keyword = "";
        String normKw = normalizeVietnamese(keyword);

        for (FriendItemRow row : itemRows) {
            boolean visible = normKw.isEmpty()
                    || row.friendName.toLowerCase(Locale.ROOT).contains(keyword.toLowerCase(Locale.ROOT))
                    || normalizeVietnamese(row.friendName).contains(normKw);
            row.setVisible(visible);
        }
        listPanel.revalidate();
        listPanel.repaint();
    }

    private void updateCount() {
        int count = 0;
        for (FriendItemRow row : itemRows) {
            if (row.isSelected()) count++;
        }
        lblSelectedCount.setText("Đã chọn: " + count + " người");
        btnAdd.setText(count > 0 ? "Thêm vào nhóm (" + count + ")" : "Thêm vào nhóm");
        lblStatus.setText(" ");
    }

    private void handleAddMembers() {
        List<String> chosen = new ArrayList<>();
        for (FriendItemRow row : itemRows) {
            if (row.isSelected()) {
                chosen.add(row.friendName);
            }
        }

        if (chosen.isEmpty()) {
            JOptionPane.showMessageDialog(
                    this,
                    "Vui lòng chọn ít nhất 1 thành viên để thêm vào nhóm!",
                    "Thông báo",
                    JOptionPane.WARNING_MESSAGE
            );
            return;
        }

        if (listener != null) {
            listener.onMembersAdded(chosen);
        }

        dispose();
    }

    private static String normalizeVietnamese(String text) {
        if (text == null || text.isEmpty()) return "";
        return Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd')
                .replace('Đ', 'D')
                .toLowerCase(Locale.ROOT);
    }

    /**
     * Dòng hiển thị bạn bè với Checkbox + Avatar + Tên
     */
    private class FriendItemRow extends JPanel {
        private final String friendName;
        private final JCheckBox checkBox;

        public FriendItemRow(String friendName) {
            this.friendName = friendName;
            setLayout(new BorderLayout(10, 0));
            setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
            setBorder(new CompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(245, 247, 250)),
                    new EmptyBorder(8, 12, 8, 12)
            ));

            checkBox = new JCheckBox();
            checkBox.setOpaque(false);
            checkBox.setFocusPainted(false);
            checkBox.addActionListener(e -> updateCount());
            add(checkBox, BorderLayout.WEST);

            JPanel infoPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
            infoPanel.setOpaque(false);

            AvatarComponent avatar = new AvatarComponent(friendName, 32, false, null);
            infoPanel.add(avatar);

            JLabel lblName = new JLabel(friendName);
            lblName.setFont(UserUITheme.FONT_BODY);
            lblName.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
            infoPanel.add(lblName);

            add(infoPanel, BorderLayout.CENTER);

            setCursor(new Cursor(Cursor.HAND_CURSOR));
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseClicked(java.awt.event.MouseEvent e) {
                    checkBox.setSelected(!checkBox.isSelected());
                    updateCount();
                }
            });
        }

        public boolean isSelected() {
            return checkBox.isSelected();
        }

        public void setSelected(boolean sel) {
            checkBox.setSelected(sel);
        }
    }
}
