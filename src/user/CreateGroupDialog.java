package user;

import server.SocketProtocol;
import user.dao.GroupDAO;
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
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutionException;

/**
 * Hộp thoại Tạo nhóm chat mới (CreateGroupDialog — U12a &amp; U12g).
 *
 * <p>Cho phép:
 * <ul>
 *   <li>Nhập tên nhóm trò chuyện mới.</li>
 *   <li>Tìm kiếm &amp; chọn bạn bè trong danh bạ hoặc thêm nhanh theo {@code @username}
 *       (bắt buộc chọn tối thiểu 1 thành viên khác ngoài người tạo).</li>
 *   <li>Tùy chọn kích hoạt Mã hóa đầu cuối (End-to-End Encryption — AES-256-GCM + RSA-2048).</li>
 *   <li>Lưu trực tiếp vào PostgreSQL qua {@link GroupDAO} (người tạo là {@code admin},
 *       thành viên mới là {@code member}) và phát sự kiện {@code GROUP_EVENT} realtime.</li>
 * </ul>
 */
public class CreateGroupDialog extends JDialog {

    private static final String GROUP_NAME_PLACEHOLDER = "Nhập tên nhóm (ví dụ: Nhóm Đồ án Java)...";
    private static final String SEARCH_PLACEHOLDER = "Tìm bạn bè hoặc nhập @username để thêm...";

    public interface OnGroupCreatedListener {
        void onGroupCreated(String groupName, List<String> members, boolean encrypted);
    }

    private final GroupDAO groupDAO = new GroupDAO();

    private JTextField txtGroupName;
    private JTextField txtSearchFriend;
    private JButton btnLookupUsername;
    private JPanel membersListPanel;
    private final List<FriendCheckItem> checkItems = new ArrayList<>();
    private final List<String> availableFriends;
    private final String preselectedUsername;
    private JCheckBox chkEncrypted;
    private JLabel lblSelectedCount;
    private JLabel lblError;
    private JButton btnCreate;
    private JButton btnCancel;

    private boolean groupCreated = false;
    private String createdGroupName = null;
    private final List<String> selectedMembers = new ArrayList<>();
    private boolean isEncrypted = true;
    private ChatDataModels.Conversation createdConversation = null;
    private final OnGroupCreatedListener listener;

    public CreateGroupDialog(Frame parent, List<String> friends, OnGroupCreatedListener listener) {
        this(parent, friends, null, null, listener);
    }

    /**
     * Khởi tạo hộp thoại Tạo nhóm và chọn sẵn một người dùng cụ thể (U8, U9).
     */
    public CreateGroupDialog(Frame parent,
                             List<String> friends,
                             String preselectedUsername,
                             String preselectedFullName,
                             OnGroupCreatedListener listener) {
        super(parent, "Tạo nhóm trò chuyện mới", true);
        this.preselectedUsername = (preselectedUsername != null && !preselectedUsername.trim().isEmpty())
                ? preselectedUsername.trim().replaceFirst("^@", "")
                : null;
        this.availableFriends = buildAvailableFriendsList(friends, this.preselectedUsername, preselectedFullName);
        this.listener = listener;

        initComponents();
        applyPreselection();
    }

    private List<String> buildAvailableFriendsList(List<String> friends, String preUsername, String preFullName) {
        List<String> result = new ArrayList<>();
        if (friends != null) {
            result.addAll(friends);
        } else if (preUsername == null && !UserSession.getInstance().isLoggedIn()) {
            result.addAll(getDefaultFriends());
        }

        if (preUsername != null) {
            boolean alreadyIncluded = false;
            for (String item : result) {
                String extracted = GroupDAO.extractUsername(item);
                if (extracted != null && extracted.equalsIgnoreCase(preUsername)) {
                    alreadyIncluded = true;
                    break;
                }
            }
            if (!alreadyIncluded) {
                String displayName = (preFullName != null && !preFullName.trim().isEmpty())
                        ? preFullName.trim()
                        : preUsername;
                result.add(0, displayName + " (@" + preUsername + ")");
            }
        }
        return result;
    }

    private void applyPreselection() {
        if (preselectedUsername == null) {
            return;
        }
        for (FriendCheckItem item : checkItems) {
            String extracted = GroupDAO.extractUsername(item.friendName);
            if (extracted != null && extracted.equalsIgnoreCase(preselectedUsername)) {
                item.setSelected(true);
            }
        }
        updateCount();
    }

    private List<String> getDefaultFriends() {
        List<String> list = new ArrayList<>();
        list.add("Trần Thị Mai (@tran_mai)");
        list.add("Lê Hoàng Nam (@nam_le)");
        list.add("Phạm Minh Tuấn (@tuan_pm)");
        list.add("Võ Thị Hồng (@hong_vo)");
        list.add("Đặng Quốc Huy (@huy_dq)");
        list.add("Nguyễn Bích Phương (@phuong_nb)");
        return list;
    }

    private void initComponents() {
        setSize(520, 640);
        setResizable(false);
        setLocationRelativeTo(getParent());
        setLayout(new BorderLayout());

        UserUITheme.applyGlobalTheme();
        getContentPane().setBackground(UserUITheme.COLOR_BACKGROUND);

        // 1. Header
        JPanel headerPanel = new JPanel(new BorderLayout());
        headerPanel.setBackground(UserUITheme.COLOR_SIDEBAR);
        headerPanel.setBorder(new EmptyBorder(16, 22, 16, 22));

        JLabel lblTitle = new JLabel("Tạo nhóm trò chuyện mới");
        lblTitle.setFont(UserUITheme.FONT_TITLE_MEDIUM);
        lblTitle.setForeground(Color.WHITE);

        JLabel lblSub = new JLabel("Thêm ít nhất 1 thành viên khác để bắt đầu cuộc trò chuyện nhóm");
        lblSub.setFont(UserUITheme.FONT_SMALL);
        lblSub.setForeground(new Color(185, 205, 230));

        JPanel titleBox = new JPanel(new GridLayout(2, 1, 0, 3));
        titleBox.setOpaque(false);
        titleBox.add(lblTitle);
        titleBox.add(lblSub);
        headerPanel.add(titleBox, BorderLayout.WEST);

        add(headerPanel, BorderLayout.NORTH);

        // 2. Body Form
        JPanel bodyPanel = new JPanel();
        bodyPanel.setLayout(new BoxLayout(bodyPanel, BoxLayout.Y_AXIS));
        bodyPanel.setOpaque(false);
        bodyPanel.setBorder(new EmptyBorder(16, 22, 10, 22));

        // 2.1. Tên nhóm
        JLabel lblGroupName = new JLabel("Tên nhóm chat *");
        lblGroupName.setFont(UserUITheme.FONT_BODY_BOLD);
        lblGroupName.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
        lblGroupName.setAlignmentX(Component.LEFT_ALIGNMENT);
        bodyPanel.add(lblGroupName);
        bodyPanel.add(Box.createVerticalStrut(6));

        txtGroupName = UserUITheme.createTextField(GROUP_NAME_PLACEHOLDER);
        txtGroupName.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        txtGroupName.setAlignmentX(Component.LEFT_ALIGNMENT);
        bodyPanel.add(txtGroupName);
        bodyPanel.add(Box.createVerticalStrut(14));

        // 2.2. Chọn thành viên
        JLabel lblMembers = new JLabel("Chọn thành viên (bắt buộc tối thiểu 1 người khác) *");
        lblMembers.setFont(UserUITheme.FONT_BODY_BOLD);
        lblMembers.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
        lblMembers.setAlignmentX(Component.LEFT_ALIGNMENT);
        bodyPanel.add(lblMembers);
        bodyPanel.add(Box.createVerticalStrut(6));

        // Thanh tìm kiếm bạn bè + nút thêm nhanh theo @username
        JPanel searchRow = new JPanel(new BorderLayout(8, 0));
        searchRow.setOpaque(false);
        searchRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        searchRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        txtSearchFriend = UserUITheme.createTextField(SEARCH_PLACEHOLDER);
        txtSearchFriend.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { filterFriends(); }
            @Override public void removeUpdate(DocumentEvent e) { filterFriends(); }
            @Override public void changedUpdate(DocumentEvent e) { filterFriends(); }
        });
        txtSearchFriend.addActionListener(e -> lookupAndAddUsername());
        searchRow.add(txtSearchFriend, BorderLayout.CENTER);

        btnLookupUsername = new JButton("+ Thêm @user");
        btnLookupUsername.setFont(UserUITheme.FONT_SMALL_BOLD);
        btnLookupUsername.setForeground(UserUITheme.COLOR_PRIMARY);
        btnLookupUsername.setBackground(new Color(235, 243, 255));
        btnLookupUsername.setFocusPainted(false);
        btnLookupUsername.setBorderPainted(false);
        btnLookupUsername.setCursor(new Cursor(Cursor.HAND_CURSOR));
        btnLookupUsername.setBorder(new EmptyBorder(6, 10, 6, 10));
        btnLookupUsername.setToolTipText("Tìm theo tên đăng nhập (@username) để thêm thành viên chưa kết bạn");
        btnLookupUsername.setVisible(UserSession.getInstance().isLoggedIn());
        btnLookupUsername.addActionListener(e -> lookupAndAddUsername());
        searchRow.add(btnLookupUsername, BorderLayout.EAST);

        bodyPanel.add(searchRow);
        bodyPanel.add(Box.createVerticalStrut(6));

        // Thanh công cụ chọn nhanh + Đếm
        JPanel toolRow = new JPanel(new BorderLayout());
        toolRow.setOpaque(false);
        toolRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
        toolRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        lblSelectedCount = new JLabel("Đã chọn: 0 người");
        lblSelectedCount.setFont(UserUITheme.FONT_SMALL_BOLD);
        lblSelectedCount.setForeground(UserUITheme.COLOR_PRIMARY);
        toolRow.add(lblSelectedCount, BorderLayout.WEST);

        JPanel quickActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        quickActions.setOpaque(false);

        JButton btnAll = new JButton("Chọn tất cả");
        styleMiniLink(btnAll);
        btnAll.addActionListener(e -> setAllSelected(true));

        JButton btnNone = new JButton("Bỏ chọn");
        styleMiniLink(btnNone);
        btnNone.addActionListener(e -> setAllSelected(false));

        quickActions.add(btnAll);
        quickActions.add(new JLabel("•"));
        quickActions.add(btnNone);
        toolRow.add(quickActions, BorderLayout.EAST);

        bodyPanel.add(toolRow);
        bodyPanel.add(Box.createVerticalStrut(6));

        // Danh sách bạn bè / ứng viên
        membersListPanel = new JPanel();
        membersListPanel.setLayout(new BoxLayout(membersListPanel, BoxLayout.Y_AXIS));
        membersListPanel.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);

        if (availableFriends.isEmpty()) {
            JPanel emptyBox = new JPanel(new GridBagLayout());
            emptyBox.setOpaque(false);
            emptyBox.setBorder(new EmptyBorder(24, 12, 24, 12));
            JLabel lblEmpty = new JLabel("Chưa có bạn bè. Hãy nhập @username phía trên rồi bấm \"+ Thêm @user\".");
            lblEmpty.setFont(UserUITheme.FONT_SMALL);
            lblEmpty.setForeground(UserUITheme.COLOR_TEXT_MUTED);
            emptyBox.add(lblEmpty);
            membersListPanel.add(emptyBox);
        } else {
            for (String friend : availableFriends) {
                FriendCheckItem item = new FriendCheckItem(friend);
                checkItems.add(item);
                membersListPanel.add(item);
            }
        }

        // Bọc danh sách ở BorderLayout.NORTH trong panel Scrollable khớp chiều rộng viewport
        // để khi chỉ có 1 (hoặc ít) thành viên, item luôn dồn lên trên và không bị kéo giãn dọc
        JPanel membersListWrapper = new ScrollableListWrapper(membersListPanel);
        JScrollPane scrollPane = new JScrollPane(membersListWrapper);
        scrollPane.setBorder(BorderFactory.createLineBorder(UserUITheme.COLOR_BORDER));
        scrollPane.getViewport().setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
        scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scrollPane.setPreferredSize(new Dimension(460, 175));
        scrollPane.setMaximumSize(new Dimension(Integer.MAX_VALUE, 175));
        scrollPane.setAlignmentX(Component.LEFT_ALIGNMENT);
        scrollPane.getVerticalScrollBar().setUnitIncrement(12);
        bodyPanel.add(scrollPane);
        bodyPanel.add(Box.createVerticalStrut(12));

        // 2.3. Tùy chọn bảo mật mã hóa E2EE
        chkEncrypted = new JCheckBox("Bật mã hóa đầu cuối (End-to-End Encryption — AES-256-GCM)", true);
        chkEncrypted.setFont(UserUITheme.FONT_BODY_BOLD);
        chkEncrypted.setForeground(UserUITheme.COLOR_PRIMARY);
        chkEncrypted.setOpaque(false);
        chkEncrypted.setFocusPainted(false);
        chkEncrypted.setAlignmentX(Component.LEFT_ALIGNMENT);
        bodyPanel.add(chkEncrypted);
        bodyPanel.add(Box.createVerticalStrut(3));

        JLabel lblEncNote = new JLabel("Sinh khóa nhóm AES-256 bọc riêng bằng RSA-2048 cho từng thành viên");
        lblEncNote.setFont(UserUITheme.FONT_SMALL);
        lblEncNote.setForeground(UserUITheme.COLOR_TEXT_SECONDARY);
        lblEncNote.setBorder(new EmptyBorder(0, 24, 0, 0));
        lblEncNote.setAlignmentX(Component.LEFT_ALIGNMENT);
        bodyPanel.add(lblEncNote);
        bodyPanel.add(Box.createVerticalStrut(8));

        // Thông báo lỗi
        lblError = new JLabel(" ");
        lblError.setFont(UserUITheme.FONT_SMALL_BOLD);
        lblError.setForeground(UserUITheme.COLOR_DANGER);
        lblError.setAlignmentX(Component.LEFT_ALIGNMENT);
        bodyPanel.add(lblError);

        add(bodyPanel, BorderLayout.CENTER);

        // 3. Footer buttons
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 14));
        footer.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
        footer.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UserUITheme.COLOR_BORDER));

        btnCancel = UserUITheme.createSecondaryButton("Hủy");
        btnCancel.addActionListener(e -> dispose());

        btnCreate = UserUITheme.createPrimaryButton("Tạo nhóm ngay");
        btnCreate.addActionListener(e -> handleCreateGroup());

        footer.add(btnCancel);
        footer.add(btnCreate);
        add(footer, BorderLayout.SOUTH);
    }

    private void lookupAndAddUsername() {
        if (!UserSession.getInstance().isLoggedIn()) {
            return;
        }
        String raw = txtSearchFriend.getText().trim();
        if (raw.isEmpty() || raw.equals(SEARCH_PLACEHOLDER)) {
            lblError.setText("⚠️ Nhập tên đăng nhập (@username) muốn thêm vào nhóm.");
            txtSearchFriend.requestFocus();
            return;
        }
        String candidateUsername = raw.replaceFirst("^@", "").trim();
        if (candidateUsername.isEmpty()) {
            return;
        }
        String currentUsername = UserSession.getInstance().getCurrentUsername();
        if (currentUsername != null && currentUsername.equalsIgnoreCase(candidateUsername)) {
            lblError.setText("⚠️ Bạn đã tự động là Quản trị viên của nhóm, hãy chọn thành viên khác.");
            return;
        }

        // Nếu đã có trong danh sách thì chỉ cần chọn sẵn
        for (FriendCheckItem item : checkItems) {
            String extracted = GroupDAO.extractUsername(item.friendName);
            if (extracted != null && extracted.equalsIgnoreCase(candidateUsername)) {
                item.setSelected(true);
                item.setVisible(true);
                txtSearchFriend.setText("");
                filterFriends();
                updateCount();
                return;
            }
        }

        long currentUserId = UserSession.getInstance().getCurrentUserId();
        btnLookupUsername.setEnabled(false);
        lblError.setText(" ");

        SwingWorker<GroupDAO.MemberKeyTarget, Void> worker = new SwingWorker<>() {
            @Override
            protected GroupDAO.MemberKeyTarget doInBackground() throws Exception {
                return groupDAO.findSelectableUserByUsername(currentUserId, candidateUsername);
            }

            @Override
            protected void done() {
                btnLookupUsername.setEnabled(true);
                try {
                    GroupDAO.MemberKeyTarget found = get();
                    if (found == null) {
                        lblError.setText("⚠️ Không tìm thấy người dùng @" + candidateUsername + " hợp lệ.");
                        return;
                    }
                    String entry = found.getDisplayName() + " (@" + found.getUsername() + ")";
                    if (checkItems.isEmpty()) {
                        membersListPanel.removeAll();
                    }
                    FriendCheckItem newItem = new FriendCheckItem(entry);
                    newItem.setSelected(true);
                    checkItems.add(0, newItem);
                    membersListPanel.add(newItem, 0);
                    txtSearchFriend.setText("");
                    filterFriends();
                    membersListPanel.revalidate();
                    membersListPanel.repaint();
                    updateCount();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    lblError.setText("⚠️ Lỗi tìm người dùng: " + (cause != null ? cause.getMessage() : ex.getMessage()));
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
        for (FriendCheckItem item : checkItems) {
            if (item.isVisible()) {
                item.setSelected(selected);
            }
        }
        updateCount();
    }

    private void filterFriends() {
        String kw = txtSearchFriend.getText().trim();
        if (kw.equals(SEARCH_PLACEHOLDER)) kw = "";
        String normKw = normalizeVietnamese(kw);

        for (FriendCheckItem item : checkItems) {
            boolean visible = normKw.isEmpty()
                    || item.friendName.toLowerCase(Locale.ROOT).contains(kw.toLowerCase(Locale.ROOT))
                    || normalizeVietnamese(item.friendName).contains(normKw);
            item.setVisible(visible);
        }
        membersListPanel.revalidate();
        membersListPanel.repaint();
    }

    private void updateCount() {
        int count = 0;
        for (FriendCheckItem item : checkItems) {
            if (item.isSelected()) count++;
        }
        lblSelectedCount.setText("Đã chọn: " + count + " người");
        lblError.setText(" ");
    }

    private void handleCreateGroup() {
        String name = txtGroupName.getText().trim();
        if (name.isEmpty() || name.equals(GROUP_NAME_PLACEHOLDER)) {
            lblError.setText("⚠️ Vui lòng nhập tên nhóm chat!");
            txtGroupName.requestFocus();
            return;
        }
        if (name.length() > 100) {
            lblError.setText("⚠️ Tên nhóm chat tối đa 100 ký tự!");
            txtGroupName.requestFocus();
            return;
        }

        selectedMembers.clear();
        String currentUsername = UserSession.getInstance().getCurrentUsername();
        for (FriendCheckItem item : checkItems) {
            if (item.isSelected()) {
                String extracted = GroupDAO.extractUsername(item.friendName);
                if (currentUsername != null && extracted != null && extracted.equalsIgnoreCase(currentUsername)) {
                    continue;
                }
                selectedMembers.add(item.friendName);
            }
        }

        if (selectedMembers.isEmpty()) {
            lblError.setText("⚠️ Bắt buộc chọn tối thiểu 1 thành viên khác tham gia nhóm!");
            return;
        }

        boolean encryptedChoice = chkEncrypted.isSelected();
        long currentUserId = UserSession.getInstance().getCurrentUserId();

        // Chế độ preview không đăng nhập (TestScreens)
        if (currentUserId <= 0) {
            groupCreated = true;
            createdGroupName = name;
            isEncrypted = encryptedChoice;
            if (listener != null) {
                listener.onGroupCreated(createdGroupName, selectedMembers, isEncrypted);
            }
            JOptionPane.showMessageDialog(
                    this,
                    "Nhóm \"" + createdGroupName + "\" đã được tạo thành công với " + selectedMembers.size() + " thành viên!",
                    "Tạo nhóm thành công",
                    JOptionPane.INFORMATION_MESSAGE
            );
            dispose();
            return;
        }

        // Chế độ chạy thật với PostgreSQL + E2EE + Socket GROUP_EVENT
        setBusy(true);
        final List<String> entriesSnapshot = new ArrayList<>(selectedMembers);
        ChatClient client = UserSession.getInstance().getChatClient();
        final Set<Long> onlineSnapshot = (client != null && client.isConnected())
                ? client.getOnlineUserIds()
                : Collections.emptySet();

        SwingWorker<GroupDAO.GroupMutationResult, Void> worker = new SwingWorker<>() {
            @Override
            protected GroupDAO.GroupMutationResult doInBackground() throws Exception {
                List<Long> memberIds = groupDAO.resolveUserIdsFromEntries(entriesSnapshot);
                memberIds.removeIf(id -> id == null || id <= 0 || id == currentUserId);
                if (memberIds.isEmpty()) {
                    throw new IllegalArgumentException(
                            "Không tìm thấy thành viên hợp lệ nào trong cơ sở dữ liệu (yêu cầu tối thiểu 1 thành viên khác).");
                }

                GroupDAO.GroupMutationResult result = groupDAO.createGroup(
                        currentUserId, name, memberIds, encryptedChoice, onlineSnapshot);

                // Bắn sự kiện GROUP_EVENT (GROUP_CREATED) qua Socket tới các thành viên
                ChatClient activeClient = UserSession.getInstance().getChatClient();
                if (activeClient != null && activeClient.isConnected() && result.getConversation() != null) {
                    activeClient.sendGroupEvent(
                            result.getConversation().getGroupId(),
                            name,
                            SocketProtocol.GroupAction.GROUP_CREATED,
                            result.getAffectedUserIds(),
                            "Nhóm \"" + name + "\" vừa được tạo"
                                    + (encryptedChoice ? " (Mã hóa đầu cuối E2EE)" : "")
                    );
                }
                return result;
            }

            @Override
            protected void done() {
                setBusy(false);
                try {
                    GroupDAO.GroupMutationResult result = get();
                    createdConversation = result.getConversation();
                    groupCreated = true;
                    createdGroupName = name;
                    isEncrypted = encryptedChoice;

                    if (listener != null) {
                        listener.onGroupCreated(createdGroupName, selectedMembers, isEncrypted);
                    }

                    StringBuilder msg = new StringBuilder();
                    msg.append("Nhóm \"").append(createdGroupName).append("\" đã được tạo thành công với ")
                            .append(createdConversation != null ? createdConversation.getGroupMembers().size() : selectedMembers.size() + 1)
                            .append(" thành viên (bạn là Admin nhóm)!");
                    if (encryptedChoice) {
                        msg.append("\nĐã kích hoạt mã hóa đầu cuối E2EE (AES-256-GCM, khóa v")
                                .append(result.getKeyVersion() != null ? result.getKeyVersion() : 1)
                                .append(").");
                        if (!result.getMissingPublicKeyUsernames().isEmpty()) {
                            msg.append("\n\nLưu ý: Các thành viên chưa đăng nhập lần đầu nên chưa có khóa công khai RSA: @")
                                    .append(String.join(", @", result.getMissingPublicKeyUsernames()))
                                    .append(".\nKhóa nhóm sẽ tự động được đồng bộ sau khi họ đăng nhập.");
                        }
                    }

                    JOptionPane.showMessageDialog(
                            CreateGroupDialog.this,
                            msg.toString(),
                            "Tạo nhóm thành công",
                            JOptionPane.INFORMATION_MESSAGE
                    );
                    dispose();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    String detail = (cause != null && cause.getMessage() != null) ? cause.getMessage() : ex.getMessage();
                    lblError.setText("⚠️ " + detail);
                    JOptionPane.showMessageDialog(
                            CreateGroupDialog.this,
                            "Không thể tạo nhóm chat:\n" + detail,
                            "Lỗi tạo nhóm",
                            JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        };
        worker.execute();
    }

    private void setBusy(boolean busy) {
        btnCreate.setEnabled(!busy);
        btnCancel.setEnabled(!busy);
        txtGroupName.setEnabled(!busy);
        txtSearchFriend.setEnabled(!busy);
        btnLookupUsername.setEnabled(!busy);
        chkEncrypted.setEnabled(!busy);
        btnCreate.setText(busy ? "Đang tạo nhóm..." : "Tạo nhóm ngay");
    }

    private static String normalizeVietnamese(String text) {
        if (text == null || text.isEmpty()) return "";
        return Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd')
                .replace('Đ', 'D')
                .toLowerCase(Locale.ROOT);
    }

    public boolean isGroupCreated() { return groupCreated; }
    public String getCreatedGroupName() { return createdGroupName; }
    public List<String> getSelectedMembers() { return selectedMembers; }
    public boolean isEncrypted() { return isEncrypted; }
    public ChatDataModels.Conversation getCreatedConversation() { return createdConversation; }

    /**
     * Wrapper đặt danh sách thành viên ở BorderLayout.NORTH và bám chiều rộng viewport,
     * tránh tình trạng ít phần tử bị kéo giãn chiều cao lấp đầy JScrollPane.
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
            return 12;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(12, visibleRect.height - 12);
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
     * Dòng hiển thị bạn bè với Checkbox + Avatar + Tên (chiều cao cố định, căn thẳng hàng ngang)
     */
    private class FriendCheckItem extends JPanel {
        private static final int ROW_HEIGHT = 44;
        private final String friendName;
        private final JCheckBox checkBox;

        public FriendCheckItem(String friendName) {
            this.friendName = friendName;
            setLayout(new BoxLayout(this, BoxLayout.X_AXIS));
            setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setBorder(new CompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(245, 247, 250)),
                    new EmptyBorder(6, 10, 6, 10)
            ));

            checkBox = new JCheckBox();
            checkBox.setOpaque(false);
            checkBox.setFocusPainted(false);
            checkBox.setAlignmentY(Component.CENTER_ALIGNMENT);
            checkBox.addActionListener(e -> updateCount());
            add(checkBox);
            add(Box.createHorizontalStrut(8));

            AvatarComponent avt = new AvatarComponent(friendName, 28, false, null);
            avt.setAlignmentY(Component.CENTER_ALIGNMENT);
            add(avt);
            add(Box.createHorizontalStrut(10));

            JLabel lbl = new JLabel(friendName);
            lbl.setFont(UserUITheme.FONT_BODY);
            lbl.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
            lbl.setAlignmentY(Component.CENTER_ALIGNMENT);
            add(lbl);
            add(Box.createHorizontalGlue());

            setCursor(new Cursor(Cursor.HAND_CURSOR));
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseClicked(java.awt.event.MouseEvent e) {
                    checkBox.setSelected(!checkBox.isSelected());
                    updateCount();
                }
            });
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension pref = super.getPreferredSize();
            return new Dimension(pref.width, Math.max(ROW_HEIGHT, pref.height));
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, ROW_HEIGHT);
        }

        @Override
        public Dimension getMaximumSize() {
            Dimension pref = getPreferredSize();
            return new Dimension(Integer.MAX_VALUE, pref.height);
        }

        public boolean isSelected() { return checkBox.isSelected(); }
        public void setSelected(boolean sel) { checkBox.setSelected(sel); }
    }
}
