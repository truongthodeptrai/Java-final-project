package user;

import server.SocketProtocol;
import user.dao.SocialDAO;
import user.dao.SpamReportDAO;
import user.service.ChatClient;
import user.service.UserSession;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;

/**
 * Hộp thoại Báo cáo Spam & Vi phạm (SpamReportDialog — U10).
 *
 * <p>Cho phép người dùng:
 * <ul>
 *   <li>Chọn phân loại lý do vi phạm ({@code category}) và nhập mô tả chi tiết ({@code reason}).</li>
 *   <li>Tùy chọn đính kèm các tin nhắn gần nhất làm bằng chứng ({@code evidence}).</li>
 *   <li>Tùy chọn đồng thời chặn người dùng bị báo cáo (xóa {@code friendships}, {@code friend_requests} 2 chiều và lưu {@code blocked_users}).</li>
 *   <li>Lưu thật vào bảng {@code spam_reports} trong PostgreSQL qua {@link SpamReportDAO} để Admin xử lý.</li>
 * </ul>
 */
public class SpamReportDialog extends JDialog {

    public interface OnSpamReportSubmittedListener {
        void onSpamReportSubmitted(ChatDataModels.SpamReport report);
    }

    private final ChatDataModels.Conversation targetConversation;
    private final String reporterUsername;
    private final OnSpamReportSubmittedListener listener;
    private final SpamReportDAO spamReportDAO = new SpamReportDAO();
    private final SocialDAO socialDAO = new SocialDAO();

    private final List<JRadioButton> reasonRadios = new ArrayList<>();
    private final ButtonGroup reasonGroup = new ButtonGroup();
    private JComboBox<GroupMemberOption> cboGroupMemberTarget;
    private JTextArea txtDescription;
    private JCheckBox chkBlock;
    private JCheckBox chkAttachEvidence;
    private JButton btnSubmit;
    private JButton btnCancel;
    private JLabel lblError;
    private boolean submitting = false;

    private static final int MAX_LOCAL_EVIDENCE_MESSAGES = 10;

    private static final String[] SPAM_REASONS = {
            "Spam tin nhắn / Quảng cáo rác không mong muốn",
            "Lừa đảo, giả mạo hoặc chứa liên kết độc hại (Scam/Phishing)",
            "Quấy rối, đe dọa hoặc dùng từ ngữ thù địch xúc phạm",
            "Nội dung phản cảm, đồi trụy hoặc vi phạm tiêu chuẩn cộng đồng",
            "Lý do khác..."
    };

    private static class GroupMemberOption {
        private final String username;
        private final String displayName;

        GroupMemberOption(String username, String displayName) {
            this.username = username;
            this.displayName = displayName;
        }

        @Override
        public String toString() {
            return displayName + " (@" + username + ")";
        }
    }

    private static class ReportSubmissionOutcome {
        private final SpamReportDAO.SubmitResult dbResult;
        private final ChatDataModels.SpamReport uiReport;

        ReportSubmissionOutcome(SpamReportDAO.SubmitResult dbResult, ChatDataModels.SpamReport uiReport) {
            this.dbResult = dbResult;
            this.uiReport = uiReport;
        }
    }

    public SpamReportDialog(Window parent,
                            ChatDataModels.Conversation targetConversation,
                            String reporterUsername,
                            OnSpamReportSubmittedListener listener) {
        super(parent, "Báo cáo vi phạm / Spam", ModalityType.APPLICATION_MODAL);
        this.targetConversation = targetConversation;
        String sessionUsername = UserSession.getInstance().getCurrentUsername();
        this.reporterUsername = (reporterUsername != null && !reporterUsername.isBlank())
                ? reporterUsername.trim()
                : (sessionUsername != null ? sessionUsername : "user");
        this.listener = listener;

        initComponents();
    }

    private void initComponents() {
        boolean isGroup = targetConversation != null && targetConversation.isGroup();
        setSize(500, isGroup ? 690 : 640);
        setResizable(false);
        setLocationRelativeTo(getParent());
        setLayout(new BorderLayout());

        UserUITheme.applyGlobalTheme();
        getContentPane().setBackground(UserUITheme.COLOR_BACKGROUND);

        // 1. Header cảnh báo màu cam nổi bật
        JPanel headerPanel = new JPanel(new BorderLayout(12, 0));
        headerPanel.setBackground(new Color(254, 243, 199));
        headerPanel.setBorder(new CompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(245, 158, 11)),
                new EmptyBorder(16, 20, 16, 20)
        ));

        JLabel iconWarning = new JLabel(ChatIcons.createWarningIcon(24, new Color(180, 83, 9)));
        headerPanel.add(iconWarning, BorderLayout.WEST);

        JPanel titleBox = new JPanel(new GridLayout(2, 1, 0, 3));
        titleBox.setOpaque(false);

        JLabel lblTitle = new JLabel("Báo cáo vi phạm / Spam");
        lblTitle.setFont(UserUITheme.FONT_TITLE_SMALL);
        lblTitle.setForeground(new Color(146, 64, 14));

        JLabel lblSub = new JLabel("Báo cáo sẽ được chuyển tới Ban Quản Trị hệ thống (Admin) để xử lý.");
        lblSub.setFont(UserUITheme.FONT_SMALL);
        lblSub.setForeground(new Color(180, 83, 9));

        titleBox.add(lblTitle);
        titleBox.add(lblSub);
        headerPanel.add(titleBox, BorderLayout.CENTER);

        add(headerPanel, BorderLayout.NORTH);

        // 2. Nội dung Form
        JPanel bodyPanel = new JPanel();
        bodyPanel.setLayout(new BoxLayout(bodyPanel, BoxLayout.Y_AXIS));
        bodyPanel.setOpaque(false);
        bodyPanel.setBorder(new EmptyBorder(16, 22, 12, 22));

        // 2.1. Thẻ thông tin đối tượng bị báo cáo
        UserUITheme.RoundedPanel targetCard = new UserUITheme.RoundedPanel(8, UserUITheme.COLOR_CARD_BACKGROUND, UserUITheme.COLOR_BORDER);
        targetCard.setLayout(new BorderLayout(12, 0));
        targetCard.setBorder(new EmptyBorder(8, 12, 8, 12));
        targetCard.setMaximumSize(new Dimension(Integer.MAX_VALUE, 56));
        targetCard.setAlignmentX(Component.LEFT_ALIGNMENT);

        String targetTitle = (targetConversation != null) ? targetConversation.getTitle() : "Người dùng";
        AvatarComponent avt = new AvatarComponent(targetTitle, 36,
                (targetConversation != null) ? targetConversation.getAvatarColor() : null,
                isGroup, null);
        targetCard.add(avt, BorderLayout.WEST);

        JPanel targetInfo = new JPanel(new GridLayout(2, 1, 0, 1));
        targetInfo.setOpaque(false);

        JLabel lblTargetName = new JLabel("Đối tượng: " + targetTitle);
        lblTargetName.setFont(UserUITheme.FONT_BODY_BOLD);
        lblTargetName.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);

        String subInfo = (targetConversation != null && targetConversation.getSubtitle() != null)
                ? targetConversation.getSubtitle()
                : "";
        JLabel lblTargetSub = new JLabel(subInfo.isEmpty() ? "Tài khoản người dùng" : subInfo);
        lblTargetSub.setFont(UserUITheme.FONT_SMALL);
        lblTargetSub.setForeground(UserUITheme.COLOR_TEXT_SECONDARY);

        targetInfo.add(lblTargetName);
        targetInfo.add(lblTargetSub);
        targetCard.add(targetInfo, BorderLayout.CENTER);

        bodyPanel.add(targetCard);
        bodyPanel.add(Box.createVerticalStrut(12));

        // Nếu đang báo cáo trong một nhóm chat, cho phép chọn thành viên vi phạm cụ thể
        if (isGroup) {
            JLabel lblPickMember = new JLabel("Chọn thành viên vi phạm trong nhóm *");
            lblPickMember.setFont(UserUITheme.FONT_BODY_BOLD);
            lblPickMember.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
            lblPickMember.setAlignmentX(Component.LEFT_ALIGNMENT);
            bodyPanel.add(lblPickMember);
            bodyPanel.add(Box.createVerticalStrut(5));

            DefaultComboBoxModel<GroupMemberOption> model = new DefaultComboBoxModel<>();
            for (ChatDataModels.GroupMember gm : targetConversation.getGroupMembers()) {
                if (gm.getUsername() != null && !gm.getUsername().equalsIgnoreCase(reporterUsername)) {
                    model.addElement(new GroupMemberOption(gm.getUsername(), gm.getDisplayName()));
                }
            }
            cboGroupMemberTarget = new JComboBox<>(model);
            cboGroupMemberTarget.setFont(UserUITheme.FONT_BODY);
            cboGroupMemberTarget.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
            cboGroupMemberTarget.setAlignmentX(Component.LEFT_ALIGNMENT);
            bodyPanel.add(cboGroupMemberTarget);
            bodyPanel.add(Box.createVerticalStrut(10));
        }

        // 2.2. Danh sách chọn lý do báo cáo
        JLabel lblReasonTitle = new JLabel("Vui lòng chọn lý do báo cáo vi phạm *");
        lblReasonTitle.setFont(UserUITheme.FONT_BODY_BOLD);
        lblReasonTitle.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
        lblReasonTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        bodyPanel.add(lblReasonTitle);
        bodyPanel.add(Box.createVerticalStrut(6));

        JPanel reasonPanel = new JPanel();
        reasonPanel.setLayout(new BoxLayout(reasonPanel, BoxLayout.Y_AXIS));
        reasonPanel.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
        reasonPanel.setBorder(new CompoundBorder(
                BorderFactory.createLineBorder(UserUITheme.COLOR_BORDER),
                new EmptyBorder(8, 12, 8, 12)
        ));
        reasonPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 160));
        reasonPanel.setAlignmentX(Component.LEFT_ALIGNMENT);

        for (int i = 0; i < SPAM_REASONS.length; i++) {
            String r = SPAM_REASONS[i];
            JRadioButton radio = new JRadioButton(r);
            radio.setFont(UserUITheme.FONT_BODY);
            radio.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
            radio.setOpaque(false);
            radio.setFocusPainted(false);
            radio.setBorder(new EmptyBorder(3, 0, 3, 0));
            if (i == 0) radio.setSelected(true); // Mặc định chọn lý do đầu tiên

            radio.addActionListener(e -> {
                if (r.startsWith("Lý do khác")) {
                    txtDescription.requestFocus();
                }
            });

            reasonGroup.add(radio);
            reasonRadios.add(radio);
            reasonPanel.add(radio);
        }
        bodyPanel.add(reasonPanel);
        bodyPanel.add(Box.createVerticalStrut(12));

        // 2.3. Mô tả chi tiết bổ sung
        JLabel lblDescTitle = new JLabel("Mô tả chi tiết thêm (Tùy chọn)");
        lblDescTitle.setFont(UserUITheme.FONT_BODY_BOLD);
        lblDescTitle.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
        lblDescTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        bodyPanel.add(lblDescTitle);
        bodyPanel.add(Box.createVerticalStrut(6));

        txtDescription = new JTextArea();
        txtDescription.setFont(UserUITheme.FONT_BODY);
        txtDescription.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
        txtDescription.setLineWrap(true);
        txtDescription.setWrapStyleWord(true);
        txtDescription.setRows(3);
        txtDescription.setBorder(new EmptyBorder(6, 8, 6, 8));

        JScrollPane descScroll = new JScrollPane(txtDescription);
        descScroll.setBorder(BorderFactory.createLineBorder(UserUITheme.COLOR_BORDER));
        descScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 75));
        descScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        bodyPanel.add(descScroll);
        bodyPanel.add(Box.createVerticalStrut(10));

        // 2.4. Tùy chọn bổ trợ
        chkBlock = new JCheckBox("Đồng thời chặn tài khoản này (Hủy kết bạn & không nhận tin nhắn)", true);
        chkBlock.setFont(UserUITheme.FONT_BODY);
        chkBlock.setForeground(UserUITheme.COLOR_DANGER);
        chkBlock.setOpaque(false);
        chkBlock.setFocusPainted(false);
        chkBlock.setAlignmentX(Component.LEFT_ALIGNMENT);
        bodyPanel.add(chkBlock);
        bodyPanel.add(Box.createVerticalStrut(4));

        chkAttachEvidence = new JCheckBox("Đính kèm các tin nhắn gần nhất làm bằng chứng xác thực", true);
        chkAttachEvidence.setFont(UserUITheme.FONT_BODY);
        chkAttachEvidence.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
        chkAttachEvidence.setOpaque(false);
        chkAttachEvidence.setFocusPainted(false);
        chkAttachEvidence.setAlignmentX(Component.LEFT_ALIGNMENT);
        bodyPanel.add(chkAttachEvidence);
        bodyPanel.add(Box.createVerticalStrut(6));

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

        btnSubmit = UserUITheme.createDangerButton("Gửi báo cáo vi phạm");
        btnSubmit.addActionListener(e -> handleSubmitReport());

        footer.add(btnCancel);
        footer.add(btnSubmit);
        add(footer, BorderLayout.SOUTH);
    }

    private void handleSubmitReport() {
        if (submitting) {
            return;
        }

        String selectedCategory = null;
        for (JRadioButton radio : reasonRadios) {
            if (radio.isSelected()) {
                selectedCategory = radio.getText();
                break;
            }
        }

        if (selectedCategory == null) {
            lblError.setText("⚠️ Vui lòng chọn một lý do báo cáo!");
            return;
        }

        String desc = txtDescription.getText().trim();
        if (selectedCategory.startsWith("Lý do khác") && desc.isEmpty()) {
            lblError.setText("⚠️ Vui lòng nhập mô tả chi tiết cho lý do báo cáo!");
            txtDescription.requestFocus();
            return;
        }

        boolean isGroup = targetConversation != null && targetConversation.isGroup();
        GroupMemberOption selectedGroupMember = null;
        if (isGroup) {
            selectedGroupMember = (cboGroupMemberTarget != null)
                    ? (GroupMemberOption) cboGroupMemberTarget.getSelectedItem()
                    : null;
            if (selectedGroupMember == null) {
                lblError.setText("⚠️ Không có thành viên hợp lệ nào trong nhóm để báo cáo!");
                return;
            }
        }

        boolean block = chkBlock.isSelected();
        boolean attachEvidence = chkAttachEvidence.isSelected();
        String localEvidence = attachEvidence ? buildLocalEvidenceSnippet() : null;
        int localEvidenceCount = (attachEvidence && targetConversation != null)
                ? Math.min(targetConversation.getMessages().size(), MAX_LOCAL_EVIDENCE_MESSAGES)
                : 0;

        String finalCategory = selectedCategory;
        String finalReason = desc.isEmpty() ? selectedCategory : desc;
        GroupMemberOption finalGroupMember = selectedGroupMember;
        String targetDisplayName = (finalGroupMember != null)
                ? finalGroupMember.displayName
                : (targetConversation != null ? targetConversation.getTitle() : "Người dùng");

        setSubmittingState(true);

        SwingWorker<ReportSubmissionOutcome, Void> worker = new SwingWorker<>() {
            @Override
            protected ReportSubmissionOutcome doInBackground() throws Exception {
                long reporterId = UserSession.getInstance().getCurrentUserId();
                if (reporterId <= 0 && reporterUsername != null && !reporterUsername.isBlank()) {
                    Long resolved = socialDAO.findUserIdByUsername(reporterUsername);
                    if (resolved != null) {
                        reporterId = resolved;
                    }
                }
                if (reporterId <= 0) {
                    throw new IllegalStateException("Bạn chưa đăng nhập phiên hợp lệ để gửi báo cáo spam.");
                }

                long reportedUserId = resolveReportedUserId(finalGroupMember);
                if (reportedUserId <= 0) {
                    throw new IllegalArgumentException(
                            "Không tìm thấy tài khoản người dùng bị báo cáo trong cơ sở dữ liệu.");
                }

                String evidenceToSave = localEvidence;
                if (attachEvidence && (evidenceToSave == null || evidenceToSave.isBlank())) {
                    evidenceToSave = spamReportDAO.fetchRecentDirectMessageEvidence(reporterId, reportedUserId);
                }

                SpamReportDAO.SubmitResult dbResult = spamReportDAO.submitReport(
                        reporterId,
                        reportedUserId,
                        finalCategory,
                        finalReason,
                        evidenceToSave,
                        block
                );

                // Nếu người dùng chọn chặn luôn -> gửi FRIEND_EVENT BLOCKED qua Socket realtime trên luồng nền
                if (dbResult.isBlocked()) {
                    ChatClient client = UserSession.getInstance().getChatClient();
                    if (client != null && client.isConnected()) {
                        client.sendFriendEvent(
                                dbResult.getReportedUserId(),
                                SocketProtocol.FriendAction.BLOCKED
                        );
                    }
                }

                DateTimeFormatter dtf = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
                String reportTime = LocalDateTime.now().format(dtf);
                String targetIdStr = String.valueOf(reportedUserId);

                ChatDataModels.SpamReport uiReport = new ChatDataModels.SpamReport(
                        targetIdStr,
                        targetDisplayName,
                        reporterUsername,
                        finalCategory,
                        finalReason,
                        dbResult.isBlocked(),
                        reportTime,
                        localEvidenceCount
                );

                return new ReportSubmissionOutcome(dbResult, uiReport);
            }

            @Override
            protected void done() {
                setSubmittingState(false);
                try {
                    ReportSubmissionOutcome outcome = get();

                    if (listener != null) {
                        listener.onSpamReportSubmitted(outcome.uiReport);
                    }

                    JOptionPane.showMessageDialog(
                            SpamReportDialog.this,
                            "✓ Báo cáo vi phạm (#" + outcome.dbResult.getReportId() + ") đối với \""
                                    + targetDisplayName + "\" đã được lưu thành công!\n"
                                    + "Ban Quản Trị hệ thống sẽ tiến hành xem xét và xử lý theo quy định.\n"
                                    + (outcome.dbResult.isBlocked()
                                    ? "Hệ thống đã đồng thời chặn và hủy kết bạn với tài khoản này."
                                    : ""),
                            "Đã gửi báo cáo",
                            JOptionPane.INFORMATION_MESSAGE
                    );
                    dispose();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    lblError.setText("⚠️ Quá trình gửi báo cáo bị gián đoạn.");
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    String detail = (cause != null && cause.getMessage() != null)
                            ? cause.getMessage()
                            : "Không thể lưu báo cáo vào cơ sở dữ liệu.";
                    lblError.setText("⚠️ " + detail);
                    JOptionPane.showMessageDialog(
                            SpamReportDialog.this,
                            "Không thể gửi báo cáo vi phạm:\n" + detail,
                            "Lỗi gửi báo cáo",
                            JOptionPane.ERROR_MESSAGE
                    );
                }
            }
        };
        worker.execute();
    }

    private long resolveReportedUserId(GroupMemberOption selectedGroupMember) throws Exception {
        if (selectedGroupMember != null) {
            Long id = socialDAO.findUserIdByUsername(selectedGroupMember.username);
            if (id != null) {
                return id;
            }
            Long byName = socialDAO.findUserIdByFullName(selectedGroupMember.displayName);
            return byName != null ? byName : -1L;
        }

        if (targetConversation == null) {
            return -1L;
        }
        if (targetConversation.getPartnerId() > 0) {
            return targetConversation.getPartnerId();
        }
        if (targetConversation.getPartnerUsername() != null && !targetConversation.getPartnerUsername().isBlank()) {
            Long id = socialDAO.findUserIdByUsername(targetConversation.getPartnerUsername());
            if (id != null) return id;
        }
        String subtitle = targetConversation.getSubtitle();
        if (subtitle != null && subtitle.trim().startsWith("@")) {
            Long id = socialDAO.findUserIdByUsername(subtitle.trim());
            if (id != null) return id;
        }
        String convId = targetConversation.getId();
        if (convId != null && convId.startsWith("chat_friend_")) {
            String candidate = convId.substring("chat_friend_".length());
            Long id = socialDAO.findUserIdByUsername(candidate);
            if (id != null) return id;
        }
        if (targetConversation.getTitle() != null && !targetConversation.getTitle().isBlank()) {
            Long id = socialDAO.findUserIdByFullName(targetConversation.getTitle());
            if (id != null) return id;
        }
        return -1L;
    }

    private String buildLocalEvidenceSnippet() {
        if (targetConversation == null || targetConversation.getMessages().isEmpty()) {
            return null;
        }
        List<ChatDataModels.ChatMessage> msgs = targetConversation.getMessages();
        int start = Math.max(0, msgs.size() - MAX_LOCAL_EVIDENCE_MESSAGES);
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < msgs.size(); i++) {
            ChatDataModels.ChatMessage m = msgs.get(i);
            if (sb.length() > 0) {
                sb.append('\n');
            }
            String time = m.getTimestamp() != null ? m.getTimestamp() : "";
            String sender = m.getSenderName() != null ? m.getSenderName() : "User";
            String content = m.getContent() != null ? m.getContent() : "";
            sb.append("[").append(time).append("] ").append(sender).append(": ").append(content);
        }
        return sb.toString();
    }

    private void setSubmittingState(boolean busy) {
        this.submitting = busy;
        btnSubmit.setEnabled(!busy);
        btnCancel.setEnabled(!busy);
        btnSubmit.setText(busy ? "Đang gửi..." : "Gửi báo cáo vi phạm");
        setCursor(Cursor.getPredefinedCursor(busy ? Cursor.WAIT_CURSOR : Cursor.DEFAULT_CURSOR));
        if (busy) {
            lblError.setForeground(UserUITheme.COLOR_PRIMARY);
            lblError.setText("Đang lưu báo cáo vào hệ thống...");
        } else {
            lblError.setForeground(UserUITheme.COLOR_DANGER);
        }
    }
}
