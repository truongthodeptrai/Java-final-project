package admin;

import java.awt.*;

// FlowLayout có wrap nhưng mặc định preferred height chỉ tính một dòng.
// Tính lại chiều cao theo độ rộng hiện có để các nút không bị khuất.
final class WrapToolbarLayout extends FlowLayout {
    WrapToolbarLayout() {
        this(12, 8);
    }

    WrapToolbarLayout(int hgap, int vgap) {
        super(FlowLayout.LEFT, hgap, vgap);
    }

    @Override
    public Dimension preferredLayoutSize(Container target) {
        synchronized (target.getTreeLock()) {
            Insets insets = target.getInsets();
            int horizontalInsets = insets.left + insets.right + 2 * getHgap();
            int available = target.getWidth() > 0
                    ? Math.max(1, target.getWidth() - horizontalInsets)
                    : Integer.MAX_VALUE;
            int rowWidth = 0;
            int rowHeight = 0;
            int width = 0;
            int height = 0;
            for (Component component : target.getComponents()) {
                if (!component.isVisible()) {
                    continue;
                }
                Dimension size = component.getPreferredSize();
                int nextWidth = rowWidth == 0 ? size.width
                        : rowWidth + getHgap() + size.width;
                if (rowWidth > 0 && nextWidth > available) {
                    width = Math.max(width, rowWidth);
                    height += rowHeight + getVgap();
                    rowWidth = 0;
                    rowHeight = 0;
                }
                rowWidth = rowWidth == 0 ? size.width : rowWidth + getHgap() + size.width;
                rowHeight = Math.max(rowHeight, size.height);
            }
            width = Math.max(width, rowWidth);
            height += rowHeight;
            return new Dimension(width + horizontalInsets,
                    height + insets.top + insets.bottom + 2 * getVgap());
        }
    }
}

