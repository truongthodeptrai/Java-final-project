package user;

import common.ConfigManager;
import common.LlmService;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Hộp thoại Trợ lý AI (LLM Assist - Mục U11h của đề bài).
 *
 * <p>Kết nối trực tiếp {@link LlmService} trên {@link SwingWorker} (không chặn EDT, không dữ liệu giả):
 * <ul>
 *   <li>Tab 1: Gợi ý phản hồi nhanh theo 5–10 tin nhắn gần nhất của cuộc chat hiện tại (đã giải mã nếu là nhóm E2EE),
 *       kèm trạng thái loading, nút "Tạo lại gợi ý" và xử lý lỗi rõ ràng.</li>
 *   <li>Tab 2: Viết lại / tinh chỉnh tin nhắn nháp theo phong cách đã chọn và áp dụng ngay vào {@link ChatInputArea}.</li>
 * </ul>
 */
public class LlmAssistDialog extends JDialog {

    private static final int MAX_CONTEXT_MESSAGES = 10;

    private static final Color COLOR_AI_PRIMARY = new Color(67, 56, 202);
    private static final Color COLOR_AI_ACCENT = new Color(99, 102, 241);
    private static final Color COLOR_ERROR_BG = new Color(254, 242, 242);
    private static final Color COLOR_ERROR_BORDER = new Color(252, 165, 165);
    private static final Color COLOR_ERROR_TEXT = new Color(185, 28, 28);
    private static final Color COLOR_INFO_BG = new Color(238, 242, 255);
    private static final Color COLOR_INFO_BORDER = new Color(199, 210, 254);

    private final Consumer<String> onApplyCallback;
    private final String conversationTitle;
    private final String initialDraftText;
    private final Callable<List<String>> contextResolver;
    private volatile List<String> resolvedRecentMessages;

    // Request tracking & worker lifecycle
    private final AtomicLong quickReplyRequestSeq = new AtomicLong(0);
    private final AtomicLong rewriteRequestSeq = new AtomicLong(0);
    private SwingWorker<QuickReplyOutcome, Void> activeQuickReplyWorker;
    private SwingWorker<String, Void> activeRewriteWorker;
    private boolean initialQuickRepliesTriggered = false;
    private boolean quickLoading = false;
    private boolean rewriteLoading = false;

    // Header
    private JLabel lblHeaderSub;

    // Tabbed Pane
    private JTabbedPane tabbedPane;

    // Tab 1 Components (Gợi ý phản hồi nhanh)
    private JLabel lblQuickGuide;
    private JButton btnRegenerateReplies;
    private JPanel quickStatusPanel;
    private JLabel lblQuickStatus;
    private JProgressBar quickProgressBar;
    private JPanel quickErrorPanel;
    private JTextArea txtQuickError;
    private JList<String> listQuickReplies;
    private DefaultListModel<String> replyListModel;
    private JTextArea txtPreviewQuick;
    private JButton btnApplyQuick;

    // Tab 2 Components (Viết lại & Tinh chỉnh tin nhắn)
    private JTextArea txtDraftInput;
    private JComboBox<String> cboTone;
    private JButton btnGenerate;
    private JPanel rewriteStatusPanel;
    private JLabel lblRewriteStatus;
    private JProgressBar rewriteProgressBar;
    private JPanel rewriteErrorPanel;
    private JTextArea txtRewriteError;
    private JTextArea txtRewriteResult;
    private JButton btnApplyRewrite;

    /**
     * Khởi tạo hộp thoại Trợ lý AI với bản nháp hiện tại (tương thích ngược).
     */
    public LlmAssistDialog(Window owner, String currentDraft, Consumer<String> onApplyCallback) {
        this(owner, null, Collections.emptyList(), null, currentDraft, onApplyCallback);
    }

    /**
     * Khởi tạo hộp thoại Trợ lý AI kèm danh sách 5–10 tin nhắn gần nhất và bản nháp hiện tại.
     *
     * @param owner           cửa sổ cha.
     * @param recentMessages  danh sách tin nhắn gần nhất (đã giải mã nếu là nhóm E2EE).
     * @param currentDraft    nội dung nháp đang có trong {@link ChatInputArea}.
     * @param onApplyCallback callback chèn nội dung đã chọn vào khung nhập chat.
     */
    public LlmAssistDialog(Window owner,
                           List<String> recentMessages,
                           String currentDraft,
                           Consumer<String> onApplyCallback) {
        this(owner, null, recentMessages, null, currentDraft, onApplyCallback);
    }

    /**
     * Khởi tạo hộp thoại Trợ lý AI đầy đủ hỗ trợ nạp/giải mã ngữ cảnh trên luồng nền {@link SwingWorker}.
     *
     * @param owner             cửa sổ cha.
     * @param conversationTitle tên cuộc trò chuyện hiện tại (để hiển thị ngữ cảnh trên header, có thể {@code null}).
     * @param recentMessages    danh sách tin nhắn gần nhất đã sẵn sàng (có thể rỗng nếu dùng {@code contextResolver}).
     * @param contextResolver   hàm chuẩn bị & giải mã 5–10 tin nhắn gần nhất trên luồng nền (có thể {@code null}).
     * @param currentDraft      nội dung nháp đang có trong {@link ChatInputArea}.
     * @param onApplyCallback   callback chèn nội dung đã chọn vào khung nhập chat.
     */
    public LlmAssistDialog(Window owner,
                           String conversationTitle,
                           List<String> recentMessages,
                           Callable<List<String>> contextResolver,
                           String currentDraft,
                           Consumer<String> onApplyCallback) {
        super(owner, "Trợ lý AI (LLM Assist) - Gợi ý phản hồi & Viết lại tin nhắn", ModalityType.APPLICATION_MODAL);
        this.conversationTitle = (conversationTitle != null && !conversationTitle.isBlank())
                ? conversationTitle.trim()
                : null;
        this.initialDraftText = sanitizeDraft(currentDraft);
        this.onApplyCallback = onApplyCallback;
        this.contextResolver = contextResolver;
        this.resolvedRecentMessages = (contextResolver == null)
                ? normalizeContextMessages(recentMessages)
                : null;

        initComponents();
        registerLifecycleHandlers();
    }

    private static String sanitizeDraft(String currentDraft) {
        if (currentDraft == null) {
            return "";
        }
        String trimmed = currentDraft.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("Nhập tin nhắn")) {
            return "";
        }
        return trimmed;
    }

    private static List<String> normalizeContextMessages(List<String> rawMessages) {
        if (rawMessages == null || rawMessages.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> cleaned = new ArrayList<>();
        for (String msg : rawMessages) {
            if (msg != null && !msg.isBlank()) {
                cleaned.add(msg.trim());
            }
        }
        if (cleaned.size() <= MAX_CONTEXT_MESSAGES) {
            return Collections.unmodifiableList(cleaned);
        }
        return Collections.unmodifiableList(
                new ArrayList<>(cleaned.subList(cleaned.size() - MAX_CONTEXT_MESSAGES, cleaned.size())));
    }

    private void initComponents() {
        setSize(730, 590);
        setMinimumSize(new Dimension(640, 500));
        setLocationRelativeTo(getOwner());
        setLayout(new BorderLayout());
        getContentPane().setBackground(UserUITheme.COLOR_BACKGROUND);

        // 1. Header Dialog
        JPanel headerPanel = new JPanel(new BorderLayout(0, 4));
        headerPanel.setBackground(COLOR_AI_PRIMARY);
        headerPanel.setBorder(new EmptyBorder(14, 20, 14, 20));

        JLabel lblHeaderTitle = new JLabel(
                "Trợ lý AI (LLM Assist)",
                ChatIcons.createAiSparkleIcon(18, Color.WHITE),
                SwingConstants.LEFT);
        lblHeaderTitle.setIconTextGap(8);
        lblHeaderTitle.setFont(UserUITheme.FONT_TITLE_MEDIUM);
        lblHeaderTitle.setForeground(Color.WHITE);
        headerPanel.add(lblHeaderTitle, BorderLayout.WEST);

        lblHeaderSub = new JLabel(buildHeaderSubtitle());
        lblHeaderSub.setFont(UserUITheme.FONT_SMALL);
        lblHeaderSub.setForeground(new Color(224, 231, 255));
        headerPanel.add(lblHeaderSub, BorderLayout.SOUTH);

        add(headerPanel, BorderLayout.NORTH);

        // 2. Tabbed Pane: 2 Chức năng chính theo Mục U11h
        tabbedPane = new JTabbedPane();
        tabbedPane.setFont(UserUITheme.FONT_BODY_BOLD);
        tabbedPane.setBackground(UserUITheme.COLOR_BACKGROUND);

        tabbedPane.addTab("Gợi ý phản hồi nhanh", createQuickRepliesTab());
        tabbedPane.addTab("Viết lại & Tinh chỉnh tin nhắn", createRewriteTab());

        add(tabbedPane, BorderLayout.CENTER);
    }

    private String buildHeaderSubtitle() {
        String modelLabel = "LLM API";
        try {
            String model = ConfigManager.getLlmModel();
            if (model != null && !model.isBlank()) {
                modelLabel = "Model: " + model;
            }
        } catch (Exception ignored) {
            // Không làm crash dialog nếu chưa tìm thấy config.properties
        }

        if (conversationTitle != null) {
            return "Cuộc trò chuyện: " + conversationTitle + "  •  " + modelLabel;
        }
        return "Kết nối trực tiếp mô hình ngôn ngữ lớn  •  " + modelLabel;
    }

    private void registerLifecycleHandlers() {
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                if (!initialQuickRepliesTriggered) {
                    initialQuickRepliesTriggered = true;
                    loadQuickReplies(false);
                }
            }

            @Override
            public void windowClosing(WindowEvent e) {
                cancelActiveWorkers();
            }
        });
    }

    @Override
    public void dispose() {
        cancelActiveWorkers();
        super.dispose();
    }

    private void cancelActiveWorkers() {
        if (activeQuickReplyWorker != null && !activeQuickReplyWorker.isDone()) {
            activeQuickReplyWorker.cancel(true);
        }
        if (activeRewriteWorker != null && !activeRewriteWorker.isDone()) {
            activeRewriteWorker.cancel(true);
        }
    }

    public void selectTab(int index) {
        if (tabbedPane != null && index >= 0 && index < tabbedPane.getTabCount()) {
            tabbedPane.setSelectedIndex(index);
        }
    }

    // =========================================================================
    // TAB 1: GỢI Ý PHẢN HỒI NHANH (LlmService.suggestReplies trên SwingWorker)
    // =========================================================================

    private JPanel createQuickRepliesTab() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
        panel.setBorder(new EmptyBorder(14, 16, 14, 16));

        // Top section: Guide + Nút "Tạo lại gợi ý" + Trạng thái loading / Banner lỗi
        JPanel topSection = new JPanel();
        topSection.setLayout(new BoxLayout(topSection, BoxLayout.Y_AXIS));
        topSection.setOpaque(false);

        JPanel guideRow = new JPanel(new BorderLayout(10, 0));
        guideRow.setOpaque(false);
        guideRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        lblQuickGuide = new JLabel("Chọn một câu gợi ý từ AI để chèn vào khung chat (nhấp đúp để áp dụng ngay):");
        lblQuickGuide.setFont(UserUITheme.FONT_BODY);
        lblQuickGuide.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
        guideRow.add(lblQuickGuide, BorderLayout.CENTER);

        btnRegenerateReplies = new JButton("Tạo lại gợi ý", ChatIcons.createAiSparkleIcon(12, Color.WHITE));
        btnRegenerateReplies.setFont(UserUITheme.FONT_SMALL_BOLD);
        btnRegenerateReplies.setForeground(Color.WHITE);
        btnRegenerateReplies.setBackground(COLOR_AI_ACCENT);
        btnRegenerateReplies.setIconTextGap(6);
        btnRegenerateReplies.setFocusPainted(false);
        btnRegenerateReplies.setBorderPainted(false);
        btnRegenerateReplies.setCursor(new Cursor(Cursor.HAND_CURSOR));
        btnRegenerateReplies.setBorder(new EmptyBorder(7, 14, 7, 14));
        btnRegenerateReplies.addActionListener(e -> loadQuickReplies(true));
        guideRow.add(btnRegenerateReplies, BorderLayout.EAST);

        topSection.add(guideRow);
        topSection.add(Box.createVerticalStrut(8));

        // Thanh trạng thái & Loading (indeterminate progress bar)
        quickStatusPanel = new JPanel(new BorderLayout(10, 0));
        quickStatusPanel.setBackground(COLOR_INFO_BG);
        quickStatusPanel.setBorder(new CompoundBorder(
                new LineBorder(COLOR_INFO_BORDER, 1, true),
                new EmptyBorder(7, 10, 7, 10)
        ));
        quickStatusPanel.setAlignmentX(Component.LEFT_ALIGNMENT);

        lblQuickStatus = new JLabel("Đang chuẩn bị gọi AI gợi ý phản hồi...");
        lblQuickStatus.setFont(UserUITheme.FONT_SMALL);
        lblQuickStatus.setForeground(COLOR_AI_PRIMARY);
        quickStatusPanel.add(lblQuickStatus, BorderLayout.CENTER);

        quickProgressBar = new JProgressBar();
        quickProgressBar.setIndeterminate(true);
        quickProgressBar.setPreferredSize(new Dimension(130, 10));
        quickStatusPanel.add(quickProgressBar, BorderLayout.EAST);

        topSection.add(quickStatusPanel);

        // Banner hiển thị lỗi rõ ràng (ẩn khi không có lỗi)
        txtQuickError = createErrorTextArea();
        quickErrorPanel = createErrorBanner(txtQuickError);
        quickErrorPanel.setVisible(false);
        topSection.add(Box.createVerticalStrut(6));
        topSection.add(quickErrorPanel);

        panel.add(topSection, BorderLayout.NORTH);

        // Danh sách gợi ý từ LLM (không dùng dữ liệu tĩnh)
        replyListModel = new DefaultListModel<>();
        listQuickReplies = new JList<>(replyListModel);
        listQuickReplies.setFont(UserUITheme.FONT_BODY);
        listQuickReplies.setFixedCellHeight(42);
        listQuickReplies.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        listQuickReplies.setCellRenderer(new QuickReplyCellRenderer());

        listQuickReplies.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                String val = listQuickReplies.getSelectedValue();
                txtPreviewQuick.setText(val != null ? val : "");
                txtPreviewQuick.setCaretPosition(0);
                updateQuickApplyButtonState();
            }
        });

        listQuickReplies.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && !quickLoading) {
                    applyQuickReply();
                }
            }
        });

        JScrollPane listScroll = new JScrollPane(listQuickReplies);
        listScroll.setBorder(new UserUITheme.RoundedLineBorder(UserUITheme.COLOR_BORDER, 8, 1));
        panel.add(listScroll, BorderLayout.CENTER);

        // Khu vực xem trước & nút áp dụng
        JPanel bottomBox = new JPanel(new BorderLayout(8, 8));
        bottomBox.setOpaque(false);

        txtPreviewQuick = new JTextArea();
        txtPreviewQuick.setFont(UserUITheme.FONT_BODY);
        txtPreviewQuick.setLineWrap(true);
        txtPreviewQuick.setWrapStyleWord(true);
        txtPreviewQuick.setEditable(false);
        txtPreviewQuick.setRows(2);
        txtPreviewQuick.setBackground(new Color(245, 248, 252));
        txtPreviewQuick.setBorder(new EmptyBorder(8, 10, 8, 10));

        JScrollPane previewScroll = new JScrollPane(txtPreviewQuick);
        previewScroll.setBorder(new UserUITheme.RoundedLineBorder(UserUITheme.COLOR_BORDER, 8, 1));
        previewScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        bottomBox.add(previewScroll, BorderLayout.CENTER);

        btnApplyQuick = UserUITheme.createPrimaryButton("Áp dụng vào khung chat");
        btnApplyQuick.setFont(UserUITheme.FONT_BODY_BOLD);
        btnApplyQuick.setPreferredSize(new Dimension(215, 42));
        btnApplyQuick.setEnabled(false);
        btnApplyQuick.addActionListener(e -> applyQuickReply());
        bottomBox.add(btnApplyQuick, BorderLayout.EAST);

        panel.add(bottomBox, BorderLayout.SOUTH);
        return panel;
    }

    /**
     * Gọi {@link LlmService#suggestReplies(List)} trên {@link SwingWorker} (không chặn EDT).
     *
     * @param showPopupOnError {@code true} khi người dùng chủ động nhấn "Tạo lại gợi ý" để hiện thêm hộp thoại lỗi.
     */
    private void loadQuickReplies(boolean showPopupOnError) {
        if (activeQuickReplyWorker != null && !activeQuickReplyWorker.isDone()) {
            activeQuickReplyWorker.cancel(true);
        }

        final long seq = quickReplyRequestSeq.incrementAndGet();
        setQuickLoadingState(true, "Đang gọi Trợ lý AI tạo gợi ý phản hồi sát ngữ cảnh...");

        SwingWorker<QuickReplyOutcome, Void> worker = new SwingWorker<>() {
            @Override
            protected QuickReplyOutcome doInBackground() throws Exception {
                ensureLlmConfigReady();

                List<String> contextMessages = resolvedRecentMessages;
                if (contextMessages == null) {
                    List<String> resolved = (contextResolver != null) ? contextResolver.call() : Collections.emptyList();
                    contextMessages = normalizeContextMessages(resolved);
                    resolvedRecentMessages = contextMessages;
                }

                List<String> suggestions = LlmService.suggestReplies(contextMessages);
                return new QuickReplyOutcome(suggestions, contextMessages.size());
            }

            @Override
            protected void done() {
                if (isCancelled() || !isDisplayable() || seq != quickReplyRequestSeq.get()) {
                    return;
                }
                try {
                    QuickReplyOutcome outcome = get();
                    replyListModel.clear();
                    for (String reply : outcome.suggestions) {
                        if (reply != null && !reply.isBlank()) {
                            replyListModel.addElement(reply.trim());
                        }
                    }

                    if (replyListModel.isEmpty()) {
                        showQuickErrorState(
                                "LLM không trả về câu gợi ý hợp lệ. Vui lòng nhấn \"Tạo lại gợi ý\" để thử lại.",
                                showPopupOnError);
                        return;
                    }

                    listQuickReplies.setSelectedIndex(0);
                    txtPreviewQuick.setText(replyListModel.getElementAt(0));
                    txtPreviewQuick.setCaretPosition(0);

                    String contextSummary = (outcome.contextCount > 0)
                            ? "dựa trên " + outcome.contextCount + " tin nhắn gần nhất"
                            : "gợi ý mở đầu cuộc trò chuyện";
                    setQuickSuccessState("Đã tạo " + replyListModel.size() + " câu gợi ý từ AI (" + contextSummary + ").");
                    lblHeaderSub.setText(buildHeaderSubtitle());
                } catch (CancellationException ignored) {
                    // Đã hủy do đóng dialog hoặc yêu cầu tạo lại mới
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    showQuickErrorState("Yêu cầu gọi LLM bị gián đoạn.", showPopupOnError);
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    showQuickErrorState(formatLlmError(cause), showPopupOnError);
                }
            }
        };

        activeQuickReplyWorker = worker;
        worker.execute();
    }

    private void setQuickLoadingState(boolean loading, String statusText) {
        quickLoading = loading;
        btnRegenerateReplies.setEnabled(!loading);
        listQuickReplies.setEnabled(!loading);
        quickErrorPanel.setVisible(false);
        quickStatusPanel.setVisible(true);
        lblQuickStatus.setText(statusText);
        quickProgressBar.setVisible(loading);
        if (loading) {
            replyListModel.clear();
            txtPreviewQuick.setText("");
        }
        updateQuickApplyButtonState();
    }

    private void setQuickSuccessState(String statusText) {
        quickLoading = false;
        btnRegenerateReplies.setEnabled(true);
        listQuickReplies.setEnabled(true);
        quickErrorPanel.setVisible(false);
        quickStatusPanel.setVisible(true);
        lblQuickStatus.setText(statusText);
        quickProgressBar.setVisible(false);
        updateQuickApplyButtonState();
    }

    private void showQuickErrorState(String errorMessage, boolean showPopup) {
        quickLoading = false;
        replyListModel.clear();
        txtPreviewQuick.setText("");
        btnRegenerateReplies.setEnabled(true);
        listQuickReplies.setEnabled(false);
        quickStatusPanel.setVisible(false);
        quickProgressBar.setVisible(false);
        txtQuickError.setText(errorMessage);
        txtQuickError.setCaretPosition(0);
        quickErrorPanel.setVisible(true);
        updateQuickApplyButtonState();

        if (showPopup && isShowing()) {
            JOptionPane.showMessageDialog(
                    this,
                    errorMessage,
                    "Lỗi Trợ lý AI (LLM)",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void updateQuickApplyButtonState() {
        String selected = listQuickReplies != null ? listQuickReplies.getSelectedValue() : null;
        if (btnApplyQuick != null) {
            btnApplyQuick.setEnabled(!quickLoading && selected != null && !selected.isBlank());
        }
    }

    private void applyQuickReply() {
        String selected = listQuickReplies.getSelectedValue();
        if (selected != null && !selected.isBlank() && onApplyCallback != null) {
            onApplyCallback.accept(selected.trim());
            dispose();
        }
    }

    // =========================================================================
    // TAB 2: VIẾT LẠI & TINH CHỈNH TIN NHẮN (LlmService.rewriteMessage trên SwingWorker)
    // =========================================================================

    private JPanel createRewriteTab() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
        panel.setBorder(new EmptyBorder(14, 16, 14, 16));

        // Khung nhập bản nháp + Chọn giọng điệu + Status/Error
        JPanel topBox = new JPanel();
        topBox.setLayout(new BoxLayout(topBox, BoxLayout.Y_AXIS));
        topBox.setOpaque(false);

        JLabel lblInput = new JLabel("Nội dung tin nhắn gốc / bản nháp cần tinh chỉnh:");
        lblInput.setFont(UserUITheme.FONT_BODY_BOLD);
        lblInput.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
        lblInput.setAlignmentX(Component.LEFT_ALIGNMENT);
        topBox.add(lblInput);
        topBox.add(Box.createVerticalStrut(6));

        txtDraftInput = new JTextArea(initialDraftText);
        txtDraftInput.setFont(UserUITheme.FONT_BODY);
        txtDraftInput.setRows(3);
        txtDraftInput.setLineWrap(true);
        txtDraftInput.setWrapStyleWord(true);
        txtDraftInput.setBorder(new EmptyBorder(6, 8, 6, 8));
        JScrollPane draftScroll = new JScrollPane(txtDraftInput);
        draftScroll.setBorder(new UserUITheme.RoundedLineBorder(UserUITheme.COLOR_BORDER, 8, 1));
        draftScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        topBox.add(draftScroll);
        topBox.add(Box.createVerticalStrut(8));

        // Tùy chọn giọng điệu & Nút chạy AI
        JPanel toneRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        toneRow.setOpaque(false);
        toneRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel lblTone = new JLabel("Phong cách viết:");
        lblTone.setFont(UserUITheme.FONT_BODY);
        toneRow.add(lblTone);

        cboTone = new JComboBox<>(new String[]{
                "Trang trọng & Chuyên nghiệp (Formal)",
                "Thân thiện & Ấm áp (Friendly)",
                "Ngắn gọn & Súc tích (Concise)",
                "Sửa chính tả & Chuẩn hóa ngữ pháp (Grammar)"
        });
        cboTone.setFont(UserUITheme.FONT_BODY);
        toneRow.add(cboTone);

        btnGenerate = new JButton("AI Viết lại", ChatIcons.createAiSparkleIcon(12, Color.WHITE));
        btnGenerate.setFont(UserUITheme.FONT_BODY_BOLD);
        btnGenerate.setForeground(Color.WHITE);
        btnGenerate.setBackground(COLOR_AI_ACCENT);
        btnGenerate.setIconTextGap(6);
        btnGenerate.setFocusPainted(false);
        btnGenerate.setBorderPainted(false);
        btnGenerate.setCursor(new Cursor(Cursor.HAND_CURSOR));
        btnGenerate.setBorder(new EmptyBorder(7, 14, 7, 14));
        btnGenerate.addActionListener(e -> runAiRewrite());
        toneRow.add(btnGenerate);

        topBox.add(toneRow);

        // Thanh trạng thái & Loading cho Tab 2
        rewriteStatusPanel = new JPanel(new BorderLayout(10, 0));
        rewriteStatusPanel.setBackground(COLOR_INFO_BG);
        rewriteStatusPanel.setBorder(new CompoundBorder(
                new LineBorder(COLOR_INFO_BORDER, 1, true),
                new EmptyBorder(7, 10, 7, 10)
        ));
        rewriteStatusPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        rewriteStatusPanel.setVisible(false);

        lblRewriteStatus = new JLabel("");
        lblRewriteStatus.setFont(UserUITheme.FONT_SMALL);
        lblRewriteStatus.setForeground(COLOR_AI_PRIMARY);
        rewriteStatusPanel.add(lblRewriteStatus, BorderLayout.CENTER);

        rewriteProgressBar = new JProgressBar();
        rewriteProgressBar.setIndeterminate(true);
        rewriteProgressBar.setPreferredSize(new Dimension(130, 10));
        rewriteStatusPanel.add(rewriteProgressBar, BorderLayout.EAST);

        topBox.add(Box.createVerticalStrut(8));
        topBox.add(rewriteStatusPanel);

        // Banner hiển thị lỗi rõ ràng cho Tab 2
        txtRewriteError = createErrorTextArea();
        rewriteErrorPanel = createErrorBanner(txtRewriteError);
        rewriteErrorPanel.setVisible(false);
        topBox.add(Box.createVerticalStrut(6));
        topBox.add(rewriteErrorPanel);

        panel.add(topBox, BorderLayout.NORTH);

        // Khung kết quả viết lại (khởi tạo rỗng, chỉ điền kết quả thật từ LlmService)
        JPanel centerBox = new JPanel(new BorderLayout(6, 6));
        centerBox.setOpaque(false);

        JLabel lblOutput = new JLabel("Kết quả AI đề xuất (bạn có thể chỉnh sửa thêm trước khi áp dụng):");
        lblOutput.setFont(UserUITheme.FONT_BODY_BOLD);
        lblOutput.setForeground(COLOR_AI_PRIMARY);
        centerBox.add(lblOutput, BorderLayout.NORTH);

        txtRewriteResult = new JTextArea();
        txtRewriteResult.setFont(UserUITheme.FONT_BODY);
        txtRewriteResult.setLineWrap(true);
        txtRewriteResult.setWrapStyleWord(true);
        txtRewriteResult.setBackground(new Color(248, 250, 255));
        txtRewriteResult.setBorder(new EmptyBorder(8, 10, 8, 10));
        txtRewriteResult.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { updateRewriteApplyButtonState(); }
            @Override public void removeUpdate(DocumentEvent e) { updateRewriteApplyButtonState(); }
            @Override public void changedUpdate(DocumentEvent e) { updateRewriteApplyButtonState(); }
        });

        JScrollPane resultScroll = new JScrollPane(txtRewriteResult);
        resultScroll.setBorder(new UserUITheme.RoundedLineBorder(COLOR_INFO_BORDER, 8, 1));
        centerBox.add(resultScroll, BorderLayout.CENTER);

        panel.add(centerBox, BorderLayout.CENTER);

        // Nút áp dụng ngay vào ChatInputArea
        JPanel bottomBox = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        bottomBox.setOpaque(false);

        btnApplyRewrite = UserUITheme.createPrimaryButton("Áp dụng vào khung chat");
        btnApplyRewrite.setFont(UserUITheme.FONT_BODY_BOLD);
        btnApplyRewrite.setPreferredSize(new Dimension(215, 42));
        btnApplyRewrite.setEnabled(false);
        btnApplyRewrite.addActionListener(e -> {
            String res = txtRewriteResult.getText().trim();
            if (!res.isEmpty() && onApplyCallback != null) {
                onApplyCallback.accept(res);
                dispose();
            }
        });
        bottomBox.add(btnApplyRewrite);

        panel.add(bottomBox, BorderLayout.SOUTH);
        return panel;
    }

    /**
     * Gọi {@link LlmService#rewriteMessage(String, String)} trên {@link SwingWorker} (không chặn EDT).
     */
    private void runAiRewrite() {
        String draft = txtDraftInput.getText().trim();
        if (draft.isEmpty()) {
            JOptionPane.showMessageDialog(
                    this,
                    "Vui lòng nhập nội dung tin nhắn gốc cần AI viết lại!",
                    "Thiếu nội dung bản nháp",
                    JOptionPane.WARNING_MESSAGE);
            txtDraftInput.requestFocusInWindow();
            return;
        }

        Object selectedItem = cboTone.getSelectedItem();
        String tone = selectedItem != null ? selectedItem.toString() : "Tự nhiên, lịch sự và rõ ràng";

        if (activeRewriteWorker != null && !activeRewriteWorker.isDone()) {
            activeRewriteWorker.cancel(true);
        }

        final long seq = rewriteRequestSeq.incrementAndGet();
        setRewriteLoadingState(true, "Đang gọi Trợ lý AI viết lại tin nhắn theo phong cách đã chọn...");

        SwingWorker<String, Void> worker = new SwingWorker<>() {
            @Override
            protected String doInBackground() throws Exception {
                ensureLlmConfigReady();
                return LlmService.rewriteMessage(draft, tone);
            }

            @Override
            protected void done() {
                if (isCancelled() || !isDisplayable() || seq != rewriteRequestSeq.get()) {
                    return;
                }
                try {
                    String rewritten = get();
                    txtRewriteResult.setText(rewritten != null ? rewritten.trim() : "");
                    txtRewriteResult.setCaretPosition(0);
                    setRewriteSuccessState("AI đã viết lại tin nhắn xong. Bạn có thể chỉnh sửa thêm rồi bấm \"Áp dụng vào khung chat\".");
                    lblHeaderSub.setText(buildHeaderSubtitle());
                } catch (CancellationException ignored) {
                    // Đã hủy do đóng dialog hoặc yêu cầu mới
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    showRewriteErrorState("Yêu cầu viết lại tin nhắn bị gián đoạn.");
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    showRewriteErrorState(formatLlmError(cause));
                }
            }
        };

        activeRewriteWorker = worker;
        worker.execute();
    }

    private void setRewriteLoadingState(boolean loading, String statusText) {
        rewriteLoading = loading;
        btnGenerate.setEnabled(!loading);
        cboTone.setEnabled(!loading);
        txtDraftInput.setEditable(!loading);
        txtRewriteResult.setEditable(!loading);
        rewriteErrorPanel.setVisible(false);
        rewriteStatusPanel.setVisible(true);
        lblRewriteStatus.setText(statusText);
        rewriteProgressBar.setVisible(loading);
        updateRewriteApplyButtonState();
    }

    private void setRewriteSuccessState(String statusText) {
        rewriteLoading = false;
        btnGenerate.setEnabled(true);
        cboTone.setEnabled(true);
        txtDraftInput.setEditable(true);
        txtRewriteResult.setEditable(true);
        rewriteErrorPanel.setVisible(false);
        rewriteStatusPanel.setVisible(true);
        lblRewriteStatus.setText(statusText);
        rewriteProgressBar.setVisible(false);
        updateRewriteApplyButtonState();
    }

    private void showRewriteErrorState(String errorMessage) {
        rewriteLoading = false;
        btnGenerate.setEnabled(true);
        cboTone.setEnabled(true);
        txtDraftInput.setEditable(true);
        txtRewriteResult.setEditable(true);
        rewriteStatusPanel.setVisible(false);
        rewriteProgressBar.setVisible(false);
        txtRewriteError.setText(errorMessage);
        txtRewriteError.setCaretPosition(0);
        rewriteErrorPanel.setVisible(true);
        updateRewriteApplyButtonState();

        if (isShowing()) {
            JOptionPane.showMessageDialog(
                    this,
                    errorMessage,
                    "Lỗi Trợ lý AI (LLM)",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void updateRewriteApplyButtonState() {
        if (btnApplyRewrite != null && txtRewriteResult != null) {
            btnApplyRewrite.setEnabled(!rewriteLoading && !txtRewriteResult.getText().trim().isEmpty());
        }
    }

    // =========================================================================
    // HELPERS: CẤU HÌNH, HIỂN THỊ LỖI & CELL RENDERER
    // =========================================================================

    /**
     * Đảm bảo cấu hình LLM sẵn sàng; nếu trước đó thiếu {@code llm.api.key}, thử nạp lại {@code config.properties}
     * để người dùng có thể sửa file cấu hình và bấm thử lại mà không cần khởi động lại ứng dụng.
     */
    private static void ensureLlmConfigReady() {
        if (!ConfigManager.isLlmConfigured()) {
            ConfigManager.reload();
        }
    }

    private static JTextArea createErrorTextArea() {
        JTextArea area = new JTextArea();
        area.setFont(UserUITheme.FONT_SMALL);
        area.setForeground(COLOR_ERROR_TEXT);
        area.setOpaque(false);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFocusable(false);
        area.setBorder(null);
        return area;
    }

    private static JPanel createErrorBanner(JTextArea errorArea) {
        JPanel banner = new JPanel(new BorderLayout(8, 0));
        banner.setBackground(COLOR_ERROR_BG);
        banner.setBorder(new CompoundBorder(
                new LineBorder(COLOR_ERROR_BORDER, 1, true),
                new EmptyBorder(8, 10, 8, 10)
        ));
        banner.setAlignmentX(Component.LEFT_ALIGNMENT);
        banner.add(errorArea, BorderLayout.CENTER);
        return banner;
    }

    /**
     * Chuyển đổi exception từ {@link ConfigManager} / {@link LlmService} thành thông báo tiếng Việt thân thiện, rõ ràng.
     */
    static String formatLlmError(Throwable cause) {
        if (cause == null) {
            return "Không thể gọi Trợ lý AI (LLM) do lỗi không xác định.";
        }

        String rawMessage = cause.getMessage() != null ? cause.getMessage().trim() : "";
        String lower = rawMessage.toLowerCase();

        if (cause instanceof IllegalStateException) {
            if (lower.contains("không tìm thấy tập tin") || lower.contains("config.properties") && lower.contains("không thể đọc")) {
                return rawMessage;
            }
            if (lower.contains("llm.api.key") || lower.contains("chưa cấu hình")) {
                return "Chưa cấu hình đầy đủ khóa API LLM (llm.api.key, llm.api.url, llm.model) trong file config.properties.\n"
                        + "Vui lòng mở file config.properties, điền llm.api.key hợp lệ rồi thử lại.";
            }
            return rawMessage.isEmpty() ? "Cấu hình LLM chưa hợp lệ." : rawMessage;
        }

        if (cause instanceof IllegalArgumentException) {
            return rawMessage.isEmpty()
                    ? "Tham số cấu hình LLM (llm.api.url) hoặc nội dung đầu vào không hợp lệ."
                    : rawMessage;
        }

        Throwable root = cause;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }

        if (root instanceof HttpTimeoutException || lower.contains("timed out") || lower.contains("timeout")) {
            return "Kết nối tới máy chủ LLM API bị quá thời gian (timeout). Vui lòng kiểm tra kết nối mạng và thử lại.";
        }
        if (root instanceof UnknownHostException || root instanceof ConnectException) {
            return "Không thể kết nối tới máy chủ LLM API. Vui lòng kiểm tra kết nối Internet và cấu hình llm.api.url trong config.properties.";
        }
        if (cause instanceof IOException) {
            if (rawMessage.contains("HTTP 401") || rawMessage.contains("HTTP 403")) {
                return "Khóa API LLM (llm.api.key) không hợp lệ hoặc không có quyền truy cập.\nChi tiết: " + rawMessage;
            }
            if (rawMessage.contains("HTTP 429")) {
                return "LLM API đang bị giới hạn tần suất (Rate Limit) hoặc đã hết hạn mức. Vui lòng chờ giây lát rồi thử lại.\nChi tiết: "
                        + rawMessage;
            }
            if (rawMessage.contains("HTTP 404")) {
                return "Không tìm thấy endpoint hoặc model LLM (HTTP 404). Vui lòng kiểm tra lại llm.api.url và llm.model trong config.properties.\nChi tiết: "
                        + rawMessage;
            }
            return rawMessage.isEmpty()
                    ? "Lỗi kết nối mạng hoặc phản hồi từ máy chủ LLM API."
                    : rawMessage;
        }

        return rawMessage.isEmpty()
                ? "Đã xảy ra lỗi khi gọi Trợ lý AI (" + cause.getClass().getSimpleName() + ")."
                : "Lỗi Trợ lý AI: " + rawMessage;
    }

    private static final class QuickReplyOutcome {
        final List<String> suggestions;
        final int contextCount;

        QuickReplyOutcome(List<String> suggestions, int contextCount) {
            this.suggestions = suggestions != null ? suggestions : Collections.emptyList();
            this.contextCount = contextCount;
        }
    }

    private static final class QuickReplyCellRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list,
                                                      Object value,
                                                      int index,
                                                      boolean isSelected,
                                                      boolean cellHasFocus) {
            JLabel label = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            String text = value != null ? value.toString() : "";
            label.setText((index + 1) + ". " + text);
            label.setToolTipText(text);
            label.setBorder(new EmptyBorder(6, 12, 6, 12));
            if (isSelected) {
                label.setBackground(new Color(238, 242, 255));
                label.setForeground(COLOR_AI_PRIMARY);
            } else {
                label.setBackground(index % 2 == 0 ? Color.WHITE : new Color(249, 250, 251));
                label.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
            }
            return label;
        }
    }
}
