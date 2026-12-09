package user;

import server.SocketProtocol;
import user.dao.GroupDAO;
import user.service.ChatClient;
import user.service.GroupEncryptionService;
import user.service.UserSession;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.security.PrivateKey;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutionException;

/**
 * Hộp thoại Quản lý nhóm chat (GroupManagementDialog — U12b–U12e &amp; U12g).
 *
 * <p>Kết nối trực tiếp PostgreSQL ({@link GroupDAO}), {@link GroupEncryptionService}
 * và TCP Socket realtime ({@link ChatClient} — {@code GROUP_EVENT}):
 * <ul>
 *   <li>U12b: Đổi tên nhóm chat (cập nhật DB &amp; broadcast {@code GROUP_RENAMED}).</li>
 *   <li>U12c: Thêm thành viên mới vào nhóm (bọc Group Key hiện tại nếu nhóm bật E2EE).</li>
 *   <li>U12d: Gán / hạ quyền Admin nhóm cho thành viên.</li>
 *   <li>U12e: Xóa thành viên — <b>chỉ Admin nhóm được xóa</b> (kiểm tra chặt cả UI và {@link GroupDAO}),
 *       tự động xoay khóa ({@code key_version + 1}) khi xóa thành viên khỏi nhóm E2EE (U12g).</li>
 *   <li>U12g: Bật / tắt Mã hóa đầu cuối E2EE cho nhóm.</li>
 * </ul>
 */
public class GroupManagementDialog extends JDialog {

    public interface GroupManagementListener {
        void onGroupUpdated(ChatDataModels.Conversation conversation);
        void onLeaveGroup(ChatDataModels.Conversation conversation);
    }

    private final GroupDAO groupDAO = new GroupDAO();
    private final ChatDataModels.Conversation conversation;
    private final String currentUsername;
    private final String currentDisplayName;
    private final List<String> allAvailableFriends;
    private final GroupManagementListener listener;

    private JLabel lblHeaderTitle;
    private JLabel lblHeaderRole;
    private JTextField txtGroupName;
    private JButton btnSaveName;
    private JLabel lblLockIcon;
    private JCheckBox chkEncrypted;
    private JLabel lblEncryptedStatus;
    private JPanel membersListPanel;
    private JLabel lblMemberCount;
    private JButton btnAddMember;
    private JButton btnLeave;

    public GroupManagementDialog(Window parent,
                                 ChatDataModels.Conversation conversation,
                                 String currentUsername,
                                 String currentDisplayName,
                                 List<String> allAvailableFriends,
                                 GroupManagementListener listener) {
        super(parent, "Quản lý nhóm: " + conversation.getTitle(), ModalityType.APPLICATION_MODAL);
        this.conversation = conversation;
        this.currentUsername = (currentUsername != null && !currentUsername.isBlank()) ? currentUsername : "user";
        this.currentDisplayName = (currentDisplayName != null && !currentDisplayName.isBlank()) ? currentDisplayName : this.currentUsername;
        this.allAvailableFriends = (allAvailableFriends != null) ? new ArrayList<>(allAvailableFriends) : new ArrayList<>();
        this.listener = listener;

        initComponents();
        if (isDbMode()) {
            reloadGroupStateFromDatabase();
        }
    }

    private boolean isDbMode() {
        return UserSession.getInstance().isLoggedIn() && conversation.getGroupId() > 0;
    }

    private boolean isCurrentUserAdmin() {
        long uid = UserSession.getInstance().getCurrentUserId();
        if (uid > 0 && conversation.isUserAdmin(uid)) {
            return true;
        }
        return conversation.isUserAdmin(currentUsername)
                || conversation.isUserAdmin(currentDisplayName)
                || (!isDbMode() && conversation.isUserAdmin("Bạn"));
    }

    private Set<Long> getRealtimeOnlineUserIds() {
        ChatClient client = UserSession.getInstance().getChatClient();
        return (client != null && client.isConnected()) ? client.getOnlineUserIds() : Collections.emptySet();
    }

    private void initComponents() {
        setSize(580, 690);
        setResizable(false);
        setLocationRelativeTo(getParent());
        setLayout(new BorderLayout());

        UserUITheme.applyGlobalTheme();
        getContentPane().setBackground(UserUITheme.COLOR_BACKGROUND);

        // 1. Header Dialog
        add(createHeaderPanel(), BorderLayout.NORTH);

        // 2. Nội dung chính: Đổi tên, Mã hóa E2EE, Danh sách thành viên
        JPanel contentPanel = new JPanel();
        contentPanel.setLayout(new BoxLayout(contentPanel, BoxLayout.Y_AXIS));
        contentPanel.setOpaque(false);
        contentPanel.setBorder(new EmptyBorder(16, 20, 16, 20));

        contentPanel.add(createRenameSection());
        contentPanel.add(Box.createVerticalStrut(14));

        contentPanel.add(createEncryptionSection());
        contentPanel.add(Box.createVerticalStrut(14));

        contentPanel.add(createMembersSection());

        add(contentPanel, BorderLayout.CENTER);

        // 3. Footer Dialog
        add(createFooterPanel(), BorderLayout.SOUTH);
    }

    private JPanel createHeaderPanel() {
        JPanel header = new JPanel(new BorderLayout(14, 0));
        header.setBackground(UserUITheme.COLOR_SIDEBAR);
        header.setBorder(new EmptyBorder(16, 20, 16, 20));

        AvatarComponent groupAvatar = new AvatarComponent(conversation.getTitle(), 48, conversation.getAvatarColor(), true, null);
        header.add(groupAvatar, BorderLayout.WEST);

        JPanel titleBox = new JPanel(new GridLayout(2, 1, 0, 3));
        titleBox.setOpaque(false);

        lblHeaderTitle = new JLabel(conversation.getTitle());
        lblHeaderTitle.setFont(UserUITheme.FONT_TITLE_MEDIUM);
        lblHeaderTitle.setForeground(Color.WHITE);

        lblHeaderRole = new JLabel();
        lblHeaderRole.setFont(UserUITheme.FONT_SMALL);
        updateHeaderRoleBanner();

        titleBox.add(lblHeaderTitle);
        titleBox.add(lblHeaderRole);
        header.add(titleBox, BorderLayout.CENTER);

        return header;
    }

    private void updateHeaderRoleBanner() {
        boolean admin = isCurrentUserAdmin();
        lblHeaderRole.setText(admin
                ? "Vai trò: Quản trị viên nhóm (Toàn quyền quản lý, phân quyền & xóa thành viên)"
                : "Vai trò: Thành viên (Chỉ Admin nhóm mới có quyền phân quyền, bật E2EE và xóa thành viên)");
        lblHeaderRole.setForeground(admin ? new Color(255, 215, 100) : new Color(185, 205, 230));
    }

    private void reloadGroupStateFromDatabase() {
        final long groupId = conversation.getGroupId();
        final long currentUserId = UserSession.getInstance().getCurrentUserId();
        final PrivateKey privateKey = UserSession.getInstance().getPrivateKey();
        final Set<Long> onlineSet = getRealtimeOnlineUserIds();

        SwingWorker<ChatDataModels.Conversation, Void> worker = new SwingWorker<>() {
            @Override
            protected ChatDataModels.Conversation doInBackground() throws Exception {
                ChatDataModels.Conversation fresh = groupDAO.getGroupConversation(groupId, currentUserId, onlineSet);
                if (fresh != null && fresh.isEncrypted()) {
                    GroupEncryptionService.getInstance().syncMissingMemberKeys(groupId, currentUserId, privateKey);
                }
                return fresh;
            }

            @Override
            protected void done() {
                try {
                    ChatDataModels.Conversation fresh = get();
                    if (fresh == null) {
                        JOptionPane.showMessageDialog(
                                GroupManagementDialog.this,
                                "Bạn không còn là thành viên của nhóm này.",
                                "Thông báo",
                                JOptionPane.WARNING_MESSAGE
                        );
                        if (listener != null) {
                            listener.onLeaveGroup(conversation);
                        }
                        dispose();
                        return;
                    }
                    conversation.setTitle(fresh.getTitle());
                    conversation.setEncrypted(fresh.isEncrypted());
                    conversation.setGroupMembers(new ArrayList<>(fresh.getGroupMembers()));

                    setTitle("Quản lý nhóm: " + conversation.getTitle());
                    lblHeaderTitle.setText(conversation.getTitle());
                    txtGroupName.setText(conversation.getTitle());
                    updateHeaderRoleBanner();
                    syncEncryptionCardUI();
                    renderMembersList();
                    if (listener != null) {
                        listener.onGroupUpdated(conversation);
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ignored) {
                }
            }
        };
        worker.execute();
    }

    /**
     * Mục 1: Đổi tên nhóm chat (U12b)
     */
    private JPanel createRenameSection() {
        JLabel lblHeader = new JLabel("TÊN NHÓM CHAT");
        lblHeader.setFont(UserUITheme.FONT_SECTION_HEADER);
        lblHeader.setForeground(UserUITheme.COLOR_TEXT_MUTED);
        lblHeader.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));

        txtGroupName = UserUITheme.createTextField(null);
        txtGroupName.setText(conversation.getTitle());
        txtGroupName.setFont(UserUITheme.FONT_BODY_BOLD);
        txtGroupName.setPreferredSize(new Dimension(340, 38));

        btnSaveName = UserUITheme.createPrimaryButton("Lưu tên");
        btnSaveName.setFont(UserUITheme.FONT_SMALL_BOLD);
        btnSaveName.addActionListener(e -> handleRenameGroup());

        row.add(txtGroupName, BorderLayout.CENTER);
        row.add(btnSaveName, BorderLayout.EAST);

        JPanel container = new JPanel();
        container.setLayout(new BoxLayout(container, BoxLayout.Y_AXIS));
        container.setOpaque(false);
        container.setAlignmentX(Component.LEFT_ALIGNMENT);
        container.add(lblHeader);
        container.add(Box.createVerticalStrut(6));
        container.add(row);

        return container;
    }

    private void handleRenameGroup() {
        String newName = txtGroupName.getText().trim();
        if (newName.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Tên nhóm không được để trống!", "Lỗi", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (newName.length() > 100) {
            JOptionPane.showMessageDialog(this, "Tên nhóm tối đa 100 ký tự!", "Lỗi", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (newName.equals(conversation.getTitle())) {
            JOptionPane.showMessageDialog(this, "Tên nhóm không có thay đổi.", "Thông báo", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        if (!isDbMode()) {
            conversation.setTitle(newName);
            setTitle("Quản lý nhóm: " + newName);
            lblHeaderTitle.setText(newName);
            if (listener != null) listener.onGroupUpdated(conversation);
            JOptionPane.showMessageDialog(this, "Đã đổi tên nhóm thành: " + newName, "Thành công", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        final long groupId = conversation.getGroupId();
        final long currentUserId = UserSession.getInstance().getCurrentUserId();
        btnSaveName.setEnabled(false);

        SwingWorker<String, Void> worker = new SwingWorker<>() {
            @Override
            protected String doInBackground() throws Exception {
                String updatedName = groupDAO.renameGroup(groupId, currentUserId, newName);
                ChatClient client = UserSession.getInstance().getChatClient();
                if (client != null && client.isConnected()) {
                    List<Long> memberIds = groupDAO.getGroupMemberIds(groupId);
                    client.sendGroupEvent(
                            groupId,
                            updatedName,
                            SocketProtocol.GroupAction.GROUP_RENAMED,
                            memberIds,
                            currentDisplayName + " đã đổi tên nhóm thành \"" + updatedName + "\""
                    );
                }
                return updatedName;
            }

            @Override
            protected void done() {
                btnSaveName.setEnabled(true);
                try {
                    String updatedName = get();
                    conversation.setTitle(updatedName);
                    setTitle("Quản lý nhóm: " + updatedName);
                    lblHeaderTitle.setText(updatedName);
                    txtGroupName.setText(updatedName);

                    if (listener != null) {
                        listener.onGroupUpdated(conversation);
                    }
                    JOptionPane.showMessageDialog(
                            GroupManagementDialog.this,
                            "Đã đổi tên nhóm thành: \"" + updatedName + "\"",
                            "Thành công",
                            JOptionPane.INFORMATION_MESSAGE
                    );
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    JOptionPane.showMessageDialog(
                            GroupManagementDialog.this,
                            "Không thể đổi tên nhóm:\n" + (cause != null ? cause.getMessage() : ex.getMessage()),
                            "Lỗi hệ thống",
                            JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        };
        worker.execute();
    }

    /**
     * Mục 2: Tùy chọn Mã hóa nhóm (End-to-End Encryption — U12g)
     */
    private JPanel createEncryptionSection() {
        UserUITheme.RoundedPanel card = new UserUITheme.RoundedPanel(10, UserUITheme.COLOR_CARD_BACKGROUND, UserUITheme.COLOR_BORDER);
        card.setLayout(new BorderLayout(12, 0));
        card.setBorder(new EmptyBorder(10, 14, 10, 14));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 68));

        lblLockIcon = new JLabel();
        card.add(lblLockIcon, BorderLayout.WEST);

        JPanel infoBox = new JPanel(new GridLayout(2, 1, 0, 2));
        infoBox.setOpaque(false);

        JLabel lblTitle = new JLabel("Mã hóa đầu cuối (End-to-End Encryption — AES-256-GCM)");
        lblTitle.setFont(UserUITheme.FONT_BODY_BOLD);
        lblTitle.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);

        lblEncryptedStatus = new JLabel();
        lblEncryptedStatus.setFont(UserUITheme.FONT_SMALL);

        infoBox.add(lblTitle);
        infoBox.add(lblEncryptedStatus);
        card.add(infoBox, BorderLayout.CENTER);

        chkEncrypted = new JCheckBox("Bật", conversation.isEncrypted());
        chkEncrypted.setFont(UserUITheme.FONT_BODY_BOLD);
        chkEncrypted.setOpaque(false);
        chkEncrypted.setFocusPainted(false);
        chkEncrypted.addActionListener(e -> handleToggleEncryption());
        card.add(chkEncrypted, BorderLayout.EAST);

        syncEncryptionCardUI();
        return card;
    }

    private void syncEncryptionCardUI() {
        boolean active = conversation.isEncrypted();
        boolean admin = isCurrentUserAdmin();

        chkEncrypted.setSelected(active);
        chkEncrypted.setEnabled(admin);
        if (!admin) {
            chkEncrypted.setToolTipText("Chỉ Quản trị viên (Admin) nhóm mới có quyền bật/tắt mã hóa E2EE");
        } else {
            chkEncrypted.setToolTipText(active ? "Tắt mã hóa đầu cuối cho các tin nhắn mới" : "Bật mã hóa đầu cuối AES-256-GCM cho nhóm");
        }

        lblLockIcon.setIcon(ChatIcons.createLockIcon(18, active ? new Color(30, 126, 68) : UserUITheme.COLOR_TEXT_MUTED));
        chkEncrypted.setForeground(active ? new Color(30, 126, 68) : UserUITheme.COLOR_TEXT_SECONDARY);
        lblEncryptedStatus.setText(active
                ? "Đang bật: Tin nhắn được mã hóa AES-256-GCM trước khi lưu DB & gửi Socket"
                : "Đang tắt: Bật để sinh Group Key AES-256 bọc RSA-2048 cho từng thành viên");
        lblEncryptedStatus.setForeground(active ? new Color(30, 126, 68) : UserUITheme.COLOR_TEXT_SECONDARY);
    }

    private void handleToggleEncryption() {
        boolean desiredState = chkEncrypted.isSelected();
        if (!isCurrentUserAdmin()) {
            chkEncrypted.setSelected(conversation.isEncrypted());
            JOptionPane.showMessageDialog(
                    this,
                    "Chỉ Quản trị viên (Admin) nhóm mới có quyền thay đổi chế độ mã hóa E2EE!",
                    "Không có quyền",
                    JOptionPane.WARNING_MESSAGE
            );
            return;
        }

        String confirmText = desiredState
                ? "Bật Mã hóa đầu cuối (E2EE) cho nhóm \"" + conversation.getTitle() + "\"?\n"
                  + "Hệ thống sẽ sinh khóa nhóm AES-256-GCM mới và bọc bằng RSA-2048 cho từng thành viên."
                : "Tắt Mã hóa đầu cuối (E2EE) cho các tin nhắn mới của nhóm \"" + conversation.getTitle() + "\"?\n"
                  + "(Các tin nhắn đã mã hóa trước đó vẫn được giải mã bình thường.)";
        int confirm = JOptionPane.showConfirmDialog(
                this,
                confirmText,
                "Xác nhận cài đặt E2EE",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE
        );
        if (confirm != JOptionPane.YES_OPTION) {
            chkEncrypted.setSelected(conversation.isEncrypted());
            return;
        }

        if (!isDbMode()) {
            conversation.setEncrypted(desiredState);
            syncEncryptionCardUI();
            if (listener != null) listener.onGroupUpdated(conversation);
            return;
        }

        final long groupId = conversation.getGroupId();
        final long currentUserId = UserSession.getInstance().getCurrentUserId();
        final Set<Long> onlineSet = getRealtimeOnlineUserIds();
        chkEncrypted.setEnabled(false);

        SwingWorker<GroupDAO.GroupMutationResult, Void> worker = new SwingWorker<>() {
            @Override
            protected GroupDAO.GroupMutationResult doInBackground() throws Exception {
                GroupDAO.GroupMutationResult result = groupDAO.setGroupEncrypted(
                        groupId, currentUserId, desiredState, onlineSet);
                ChatClient client = UserSession.getInstance().getChatClient();
                if (client != null && client.isConnected()) {
                    client.sendGroupEvent(
                            groupId,
                            conversation.getTitle(),
                            SocketProtocol.GroupAction.E2EE_ENABLED,
                            result.getAffectedUserIds(),
                            desiredState
                                    ? ("ENABLED:v" + (result.getKeyVersion() != null ? result.getKeyVersion() : 1))
                                    : "DISABLED"
                    );
                }
                return result;
            }

            @Override
            protected void done() {
                try {
                    GroupDAO.GroupMutationResult result = get();
                    conversation.setEncrypted(desiredState);
                    if (result.getConversation() != null) {
                        conversation.setGroupMembers(new ArrayList<>(result.getConversation().getGroupMembers()));
                    }
                    syncEncryptionCardUI();
                    if (listener != null) {
                        listener.onGroupUpdated(conversation);
                    }

                    StringBuilder msg = new StringBuilder();
                    if (desiredState) {
                        msg.append("Đã bật Mã hóa đầu cuối E2EE cho nhóm (khóa phiên bản v")
                                .append(result.getKeyVersion() != null ? result.getKeyVersion() : 1)
                                .append(").");
                        if (!result.getMissingPublicKeyUsernames().isEmpty()) {
                            msg.append("\n\nLưu ý: Thành viên chưa đăng nhập lần đầu nên chưa có khóa công khai RSA: @")
                                    .append(String.join(", @", result.getMissingPublicKeyUsernames()));
                        }
                    } else {
                        msg.append("Đã tắt Mã hóa đầu cuối cho các tin nhắn mới.");
                    }
                    JOptionPane.showMessageDialog(
                            GroupManagementDialog.this,
                            msg.toString(),
                            "Cập nhật E2EE thành công",
                            JOptionPane.INFORMATION_MESSAGE
                    );
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    syncEncryptionCardUI();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    syncEncryptionCardUI();
                    JOptionPane.showMessageDialog(
                            GroupManagementDialog.this,
                            "Không thể cập nhật trạng thái mã hóa E2EE:\n"
                                    + (cause != null ? cause.getMessage() : ex.getMessage()),
                            "Lỗi E2EE",
                            JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        };
        worker.execute();
    }

    /**
     * Mục 3: Danh sách thành viên, Nút Thêm, Badge Admin/Member, Gán Admin, Xóa thành viên
     */
    private JPanel createMembersSection() {
        JPanel section = new JPanel(new BorderLayout(0, 8));
        section.setOpaque(false);
        section.setAlignmentX(Component.LEFT_ALIGNMENT);

        // Header mục thành viên + Nút "+ Thêm thành viên"
        JPanel headerRow = new JPanel(new BorderLayout());
        headerRow.setOpaque(false);

        lblMemberCount = new JLabel("THÀNH VIÊN NHÓM (" + conversation.getGroupMembers().size() + ")");
        lblMemberCount.setFont(UserUITheme.FONT_SECTION_HEADER);
        lblMemberCount.setForeground(UserUITheme.COLOR_TEXT_MUTED);
        headerRow.add(lblMemberCount, BorderLayout.WEST);

        btnAddMember = new JButton("+ Thêm thành viên");
        btnAddMember.setFont(UserUITheme.FONT_SMALL_BOLD);
        btnAddMember.setForeground(UserUITheme.COLOR_PRIMARY);
        btnAddMember.setBackground(new Color(235, 243, 255));
        btnAddMember.setFocusPainted(false);
        btnAddMember.setBorderPainted(false);
        btnAddMember.setCursor(new Cursor(Cursor.HAND_CURSOR));
        btnAddMember.setBorder(new EmptyBorder(5, 10, 5, 10));
        btnAddMember.addActionListener(e -> openAddMemberDialog());
        headerRow.add(btnAddMember, BorderLayout.EAST);

        section.add(headerRow, BorderLayout.NORTH);

        // Danh sách cuộn chứa các dòng thành viên
        membersListPanel = new JPanel();
        membersListPanel.setLayout(new BoxLayout(membersListPanel, BoxLayout.Y_AXIS));
        membersListPanel.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);

        renderMembersList();

        JScrollPane scrollPane = new JScrollPane(membersListPanel);
        scrollPane.setBorder(BorderFactory.createLineBorder(UserUITheme.COLOR_BORDER));
        scrollPane.setPreferredSize(new Dimension(520, 240));
        scrollPane.getVerticalScrollBar().setUnitIncrement(14);
        scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        section.add(scrollPane, BorderLayout.CENTER);

        return section;
    }

    private void renderMembersList() {
        membersListPanel.removeAll();
        List<ChatDataModels.GroupMember> members = conversation.getGroupMembers();
        lblMemberCount.setText("THÀNH VIÊN NHÓM (" + members.size() + ")");

        boolean currentAdmin = isCurrentUserAdmin();
        long currentUserId = UserSession.getInstance().getCurrentUserId();

        for (ChatDataModels.GroupMember gm : members) {
            JPanel row = new JPanel(new BorderLayout(10, 0));
            row.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
            row.setBorder(new CompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(245, 247, 250)),
                    new EmptyBorder(8, 12, 8, 12)
            ));
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 54));

            // Left: Avatar + Tên + Badge
            JPanel leftPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
            leftPanel.setOpaque(false);

            AvatarComponent avatar = new AvatarComponent(gm.getDisplayName(), 34, gm.getAvatarColor(), false, gm.isOnline());
            leftPanel.add(avatar);

            JPanel nameBox = new JPanel(new GridLayout(2, 1, 0, 1));
            nameBox.setOpaque(false);

            boolean isSelf = (currentUserId > 0 && gm.getUserId() == currentUserId)
                    || (gm.getUsername() != null && gm.getUsername().equalsIgnoreCase(currentUsername))
                    || (!isDbMode() && gm.getDisplayName().contains("Bạn"));

            JLabel lblName = new JLabel(gm.getDisplayName() + (isSelf ? " (Bạn)" : ""));
            lblName.setFont(UserUITheme.FONT_BODY_BOLD);
            lblName.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);

            JLabel lblUser = new JLabel("@" + gm.getUsername());
            lblUser.setFont(UserUITheme.FONT_SMALL);
            lblUser.setForeground(UserUITheme.COLOR_TEXT_SECONDARY);

            nameBox.add(lblName);
            nameBox.add(lblUser);
            leftPanel.add(nameBox);

            // Badge Admin / Member
            leftPanel.add(createRoleBadge(gm.isAdmin()));

            row.add(leftPanel, BorderLayout.WEST);

            // Right: Bộ nút thao tác "Gán quyền Admin" và "Xóa thành viên" (CHỈ ADMIN NHÓM)
            JPanel actionsPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            actionsPanel.setOpaque(false);

            if (!isSelf) {
                // Nút Gán / Hạ quyền Admin (U12d)
                JButton btnToggleAdmin = new JButton(gm.isAdmin() ? "Hạ quyền" : "Gán Admin");
                btnToggleAdmin.setFont(UserUITheme.FONT_SMALL);
                btnToggleAdmin.setFocusPainted(false);
                btnToggleAdmin.setBorder(new EmptyBorder(4, 8, 4, 8));
                btnToggleAdmin.setCursor(new Cursor(Cursor.HAND_CURSOR));

                if (gm.isAdmin()) {
                    btnToggleAdmin.setForeground(UserUITheme.COLOR_TEXT_SECONDARY);
                    btnToggleAdmin.setBackground(new Color(240, 242, 245));
                } else {
                    btnToggleAdmin.setForeground(UserUITheme.COLOR_PRIMARY);
                    btnToggleAdmin.setBackground(new Color(235, 243, 255));
                }

                btnToggleAdmin.setEnabled(currentAdmin);
                if (!currentAdmin) {
                    btnToggleAdmin.setToolTipText("Chỉ Quản trị viên nhóm mới có quyền gán/gỡ quyền Admin");
                } else {
                    btnToggleAdmin.addActionListener(e -> handleToggleAdminRole(gm, btnToggleAdmin));
                }
                actionsPanel.add(btnToggleAdmin);

                // Nút Xóa thành viên (U12e — kiểm tra chặt quyền Admin ở cả UI và DAO)
                JButton btnRemove = new JButton("Xóa");
                btnRemove.setFont(UserUITheme.FONT_SMALL_BOLD);
                btnRemove.setForeground(UserUITheme.COLOR_DANGER);
                btnRemove.setBackground(new Color(255, 235, 235));
                btnRemove.setFocusPainted(false);
                btnRemove.setBorderPainted(false);
                btnRemove.setBorder(new EmptyBorder(4, 10, 4, 10));
                btnRemove.setCursor(new Cursor(Cursor.HAND_CURSOR));

                btnRemove.setEnabled(currentAdmin);
                if (!currentAdmin) {
                    btnRemove.setToolTipText("Chỉ Quản trị viên (Admin) nhóm mới có quyền xóa thành viên");
                } else {
                    btnRemove.addActionListener(e -> handleRemoveMember(gm, btnRemove));
                }
                actionsPanel.add(btnRemove);
            }

            row.add(actionsPanel, BorderLayout.EAST);
            membersListPanel.add(row);
        }

        membersListPanel.revalidate();
        membersListPanel.repaint();
    }

    /**
     * Tạo Badge "Admin" hoặc "Member" chuẩn nhận diện thương hiệu
     */
    private JPanel createRoleBadge(boolean isAdmin) {
        JPanel badge = new JPanel(new FlowLayout(FlowLayout.CENTER, 6, 2));
        badge.setOpaque(true);

        if (isAdmin) {
            badge.setBackground(new Color(254, 243, 199));
            badge.setBorder(new UserUITheme.RoundedLineBorder(new Color(245, 158, 11), 8, 1));

            JLabel lbl = new JLabel("Admin");
            lbl.setFont(new Font(UserUITheme.FONT_FAMILY, Font.BOLD, 10));
            lbl.setForeground(new Color(180, 83, 9));
            badge.add(lbl);
        } else {
            badge.setBackground(new Color(241, 245, 249));
            badge.setBorder(new UserUITheme.RoundedLineBorder(new Color(203, 213, 225), 8, 1));

            JLabel lbl = new JLabel("Member");
            lbl.setFont(new Font(UserUITheme.FONT_FAMILY, Font.PLAIN, 10));
            lbl.setForeground(new Color(71, 85, 105));
            badge.add(lbl);
        }

        return badge;
    }

    private void handleToggleAdminRole(ChatDataModels.GroupMember gm, JButton triggerBtn) {
        if (!isCurrentUserAdmin()) {
            JOptionPane.showMessageDialog(
                    this,
                    "Chỉ Quản trị viên (Admin) nhóm mới có quyền phân quyền thành viên!",
                    "Không có quyền",
                    JOptionPane.WARNING_MESSAGE
            );
            return;
        }

        boolean newRole = !gm.isAdmin();
        String actionName = newRole ? "gán quyền Admin" : "hạ quyền Admin";

        int confirm = JOptionPane.showConfirmDialog(
                this,
                "Bạn có chắc muốn " + actionName + " cho \"" + gm.getDisplayName() + "\" (@" + gm.getUsername() + ")?",
                "Xác nhận phân quyền",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE
        );
        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }

        if (!isDbMode()) {
            conversation.setMemberAdmin(gm.getUsername(), newRole);
            renderMembersList();
            if (listener != null) listener.onGroupUpdated(conversation);
            return;
        }

        final long groupId = conversation.getGroupId();
        final long currentUserId = UserSession.getInstance().getCurrentUserId();
        final Set<Long> onlineSet = getRealtimeOnlineUserIds();
        triggerBtn.setEnabled(false);

        SwingWorker<List<ChatDataModels.GroupMember>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<ChatDataModels.GroupMember> doInBackground() throws Exception {
                List<ChatDataModels.GroupMember> updated = groupDAO.updateMemberRole(
                        groupId, currentUserId, gm.getUserId(), newRole, onlineSet);
                ChatClient client = UserSession.getInstance().getChatClient();
                if (client != null && client.isConnected()) {
                    client.sendGroupEvent(
                            groupId,
                            conversation.getTitle(),
                            SocketProtocol.GroupAction.ROLE_UPDATED,
                            Collections.singletonList(gm.getUserId()),
                            currentDisplayName + " đã " + actionName + " cho " + gm.getDisplayName()
                    );
                }
                return updated;
            }

            @Override
            protected void done() {
                try {
                    List<ChatDataModels.GroupMember> updated = get();
                    conversation.setGroupMembers(new ArrayList<>(updated));
                    updateHeaderRoleBanner();
                    syncEncryptionCardUI();
                    renderMembersList();
                    if (listener != null) {
                        listener.onGroupUpdated(conversation);
                    }
                    JOptionPane.showMessageDialog(
                            GroupManagementDialog.this,
                            "Đã " + actionName + " cho " + gm.getDisplayName() + " thành công!",
                            "Phân quyền thành công",
                            JOptionPane.INFORMATION_MESSAGE
                    );
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    triggerBtn.setEnabled(isCurrentUserAdmin());
                    JOptionPane.showMessageDialog(
                            GroupManagementDialog.this,
                            "Không thể cập nhật quyền thành viên:\n" + (cause != null ? cause.getMessage() : ex.getMessage()),
                            "Lỗi phân quyền",
                            JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        };
        worker.execute();
    }

    private void handleRemoveMember(ChatDataModels.GroupMember gm, JButton triggerBtn) {
        // Kiểm tra quyền Admin tầng UI (tầng GroupDAO cũng kiểm tra chặt trong DB)
        if (!isCurrentUserAdmin()) {
            JOptionPane.showMessageDialog(
                    this,
                    "Chỉ Quản trị viên (Admin) nhóm mới có quyền xóa thành viên khỏi nhóm!",
                    "Không có quyền",
                    JOptionPane.WARNING_MESSAGE
            );
            return;
        }

        StringBuilder confirmMsg = new StringBuilder();
        confirmMsg.append("Bạn có chắc muốn xóa \"")
                .append(gm.getDisplayName())
                .append("\" (@").append(gm.getUsername()).append(") khỏi nhóm?");
        if (conversation.isEncrypted()) {
            confirmMsg.append("\n\nNhóm đang bật mã hóa E2EE: hệ thống sẽ tự động xoay khóa (key_version + 1)\n"
                    + "chỉ phân phối cho các thành viên còn lại để bảo mật các tin nhắn sau này.");
        }

        int confirm = JOptionPane.showConfirmDialog(
                this,
                confirmMsg.toString(),
                "Xác nhận xóa thành viên",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
        );
        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }

        if (!isDbMode()) {
            conversation.removeGroupMember(gm.getUsername());
            renderMembersList();
            if (listener != null) listener.onGroupUpdated(conversation);
            return;
        }

        final long groupId = conversation.getGroupId();
        final long currentUserId = UserSession.getInstance().getCurrentUserId();
        final long targetUserId = gm.getUserId();
        final Set<Long> onlineSet = getRealtimeOnlineUserIds();
        triggerBtn.setEnabled(false);

        SwingWorker<GroupDAO.GroupMutationResult, Void> worker = new SwingWorker<>() {
            @Override
            protected GroupDAO.GroupMutationResult doInBackground() throws Exception {
                GroupDAO.GroupMutationResult result = groupDAO.removeMember(
                        groupId, currentUserId, targetUserId, onlineSet);
                ChatClient client = UserSession.getInstance().getChatClient();
                if (client != null && client.isConnected()) {
                    // Gửi MEMBER_REMOVED gồm targetUserId để cả thành viên bị xóa lẫn thành viên còn lại nhận sự kiện
                    client.sendGroupEvent(
                            groupId,
                            conversation.getTitle(),
                            SocketProtocol.GroupAction.MEMBER_REMOVED,
                            Collections.singletonList(targetUserId),
                            currentDisplayName + " đã xóa " + gm.getDisplayName() + " khỏi nhóm"
                    );
                    if (result.isKeyRotated()) {
                        List<Long> remainingIds = groupDAO.getGroupMemberIds(groupId);
                        client.sendGroupEvent(
                                groupId,
                                conversation.getTitle(),
                                SocketProtocol.GroupAction.KEY_ROTATED,
                                remainingIds,
                                "Đã xoay khóa nhóm E2EE sang phiên bản v" + result.getKeyVersion()
                        );
                    }
                }
                return result;
            }

            @Override
            protected void done() {
                try {
                    GroupDAO.GroupMutationResult result = get();
                    if (result.getConversation() != null) {
                        conversation.setGroupMembers(new ArrayList<>(result.getConversation().getGroupMembers()));
                    } else {
                        conversation.removeGroupMember(gm.getUsername());
                    }
                    renderMembersList();
                    if (listener != null) {
                        listener.onGroupUpdated(conversation);
                    }

                    StringBuilder notice = new StringBuilder();
                    notice.append("Đã xóa ").append(gm.getDisplayName()).append(" khỏi nhóm.");
                    if (result.isKeyRotated()) {
                        notice.append("\nĐã tự động xoay khóa nhóm E2EE sang phiên bản v")
                                .append(result.getKeyVersion())
                                .append(" chỉ cho các thành viên còn lại.");
                    }
                    JOptionPane.showMessageDialog(
                            GroupManagementDialog.this,
                            notice.toString(),
                            "Đã xóa thành viên",
                            JOptionPane.INFORMATION_MESSAGE
                    );
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    triggerBtn.setEnabled(isCurrentUserAdmin());
                    JOptionPane.showMessageDialog(
                            GroupManagementDialog.this,
                            "Không thể xóa thành viên:\n" + (cause != null ? cause.getMessage() : ex.getMessage()),
                            "Lỗi xóa thành viên",
                            JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        };
        worker.execute();
    }

    private void openAddMemberDialog() {
        // Lọc chính xác bạn bè chưa có trong nhóm theo username
        Set<String> existingUsernames = new HashSet<>();
        for (ChatDataModels.GroupMember gm : conversation.getGroupMembers()) {
            if (gm.getUsername() != null && !gm.getUsername().isBlank()) {
                existingUsernames.add(gm.getUsername().trim().toLowerCase(Locale.ROOT));
            }
        }

        List<String> unjoined = new ArrayList<>();
        for (String friend : allAvailableFriends) {
            String uname = GroupDAO.extractUsername(friend);
            boolean exists = uname != null && existingUsernames.contains(uname.toLowerCase(Locale.ROOT));
            if (!exists) {
                unjoined.add(friend);
            }
        }

        AddGroupMemberDialog dialog = new AddGroupMemberDialog(this, unjoined, existingUsernames, newMembers -> {
            if (newMembers == null || newMembers.isEmpty()) {
                return;
            }
            if (!isDbMode()) {
                for (String f : newMembers) {
                    String cleanName = f.replaceAll("\\(.*?\\)", "").trim();
                    String extracted = GroupDAO.extractUsername(f);
                    String userTag = (extracted != null && !extracted.isBlank())
                            ? extracted
                            : cleanName.toLowerCase().replace(" ", "_");
                    conversation.addGroupMember(new ChatDataModels.GroupMember(userTag, cleanName, false));
                }
                renderMembersList();
                if (listener != null) listener.onGroupUpdated(conversation);
                return;
            }

            final long groupId = conversation.getGroupId();
            final long currentUserId = UserSession.getInstance().getCurrentUserId();
            final PrivateKey privateKey = UserSession.getInstance().getPrivateKey();
            final Set<Long> onlineSet = getRealtimeOnlineUserIds();
            final List<String> entriesCopy = new ArrayList<>(newMembers);
            btnAddMember.setEnabled(false);

            SwingWorker<GroupDAO.GroupMutationResult, Void> worker = new SwingWorker<>() {
                @Override
                protected GroupDAO.GroupMutationResult doInBackground() throws Exception {
                    List<Long> newUserIds = groupDAO.resolveUserIdsFromEntries(entriesCopy);
                    if (newUserIds.isEmpty()) {
                        throw new IllegalArgumentException("Không tìm thấy tài khoản hợp lệ nào để thêm vào nhóm.");
                    }
                    GroupDAO.GroupMutationResult result = groupDAO.addMembers(
                            groupId, currentUserId, newUserIds, privateKey, onlineSet);
                    ChatClient client = UserSession.getInstance().getChatClient();
                    if (client != null && client.isConnected()) {
                        client.sendGroupEvent(
                                groupId,
                                conversation.getTitle(),
                                SocketProtocol.GroupAction.MEMBER_ADDED,
                                result.getAffectedUserIds(),
                                currentDisplayName + " đã thêm " + result.getAffectedUserIds().size() + " thành viên mới vào nhóm"
                        );
                    }
                    return result;
                }

                @Override
                protected void done() {
                    btnAddMember.setEnabled(true);
                    try {
                        GroupDAO.GroupMutationResult result = get();
                        if (result.getConversation() != null) {
                            conversation.setGroupMembers(new ArrayList<>(result.getConversation().getGroupMembers()));
                        }
                        renderMembersList();
                        if (listener != null) {
                            listener.onGroupUpdated(conversation);
                        }

                        StringBuilder notice = new StringBuilder();
                        notice.append("Đã thêm ").append(result.getAffectedUserIds().size()).append(" thành viên mới vào nhóm!");
                        if (conversation.isEncrypted() && result.getKeyVersion() != null) {
                            notice.append("\nĐã bọc và phân phối khóa nhóm E2EE (v")
                                    .append(result.getKeyVersion())
                                    .append(") cho thành viên mới.");
                            if (!result.getMissingPublicKeyUsernames().isEmpty()) {
                                notice.append("\n\nLưu ý: Thành viên chưa đăng nhập lần đầu nên chưa có khóa công khai RSA: @")
                                        .append(String.join(", @", result.getMissingPublicKeyUsernames()));
                            }
                        }
                        JOptionPane.showMessageDialog(
                                GroupManagementDialog.this,
                                notice.toString(),
                                "Thêm thành viên thành công",
                                JOptionPane.INFORMATION_MESSAGE
                        );
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    } catch (ExecutionException ex) {
                        Throwable cause = ex.getCause();
                        JOptionPane.showMessageDialog(
                                GroupManagementDialog.this,
                                "Không thể thêm thành viên vào nhóm:\n"
                                        + (cause != null ? cause.getMessage() : ex.getMessage()),
                                "Lỗi thêm thành viên",
                                JOptionPane.ERROR_MESSAGE
                        );
                    }
                }
            };
            worker.execute();
        });
        dialog.setVisible(true);
    }

    private JPanel createFooterPanel() {
        JPanel footer = new JPanel(new BorderLayout());
        footer.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
        footer.setBorder(new CompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UserUITheme.COLOR_BORDER),
                new EmptyBorder(10, 16, 10, 16)
        ));

        btnLeave = UserUITheme.createDangerButton("Rời nhóm");
        btnLeave.setFont(UserUITheme.FONT_SMALL_BOLD);
        btnLeave.setBorder(new EmptyBorder(8, 14, 8, 14));
        btnLeave.addActionListener(e -> handleLeaveGroup());
        footer.add(btnLeave, BorderLayout.WEST);

        JButton btnClose = UserUITheme.createSecondaryButton("Đóng");
        btnClose.setFont(UserUITheme.FONT_SMALL_BOLD);
        btnClose.setBorder(new EmptyBorder(8, 16, 8, 16));
        btnClose.addActionListener(e -> dispose());
        footer.add(btnClose, BorderLayout.EAST);

        return footer;
    }

    private void handleLeaveGroup() {
        int confirm = JOptionPane.showConfirmDialog(
                this,
                "Bạn có chắc muốn rời khỏi nhóm \"" + conversation.getTitle() + "\"?",
                "Rời nhóm chat",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
        );
        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }

        if (!isDbMode()) {
            if (listener != null) {
                listener.onLeaveGroup(conversation);
            }
            dispose();
            return;
        }

        final long groupId = conversation.getGroupId();
        final long currentUserId = UserSession.getInstance().getCurrentUserId();
        btnLeave.setEnabled(false);

        SwingWorker<GroupDAO.GroupMutationResult, Void> worker = new SwingWorker<>() {
            @Override
            protected GroupDAO.GroupMutationResult doInBackground() throws Exception {
                GroupDAO.GroupMutationResult result = groupDAO.leaveGroup(groupId, currentUserId);
                ChatClient client = UserSession.getInstance().getChatClient();
                if (client != null && client.isConnected()) {
                    client.sendGroupEvent(
                            groupId,
                            conversation.getTitle(),
                            SocketProtocol.GroupAction.MEMBER_REMOVED,
                            result.getAffectedUserIds(),
                            currentDisplayName + " đã rời khỏi nhóm"
                    );
                    if (result.isKeyRotated()) {
                        client.sendGroupEvent(
                                groupId,
                                conversation.getTitle(),
                                SocketProtocol.GroupAction.KEY_ROTATED,
                                result.getAffectedUserIds(),
                                "Đã xoay khóa nhóm E2EE sang phiên bản v" + result.getKeyVersion()
                        );
                    }
                }
                return result;
            }

            @Override
            protected void done() {
                btnLeave.setEnabled(true);
                try {
                    get();
                    if (listener != null) {
                        listener.onLeaveGroup(conversation);
                    }
                    dispose();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    JOptionPane.showMessageDialog(
                            GroupManagementDialog.this,
                            "Không thể rời nhóm:\n" + (cause != null ? cause.getMessage() : ex.getMessage()),
                            "Lỗi hệ thống",
                            JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        };
        worker.execute();
    }
}
