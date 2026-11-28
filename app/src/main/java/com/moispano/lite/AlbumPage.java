package com.moispano.lite;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 作品 — the gallery, with three independent filters and a separate debug drawer.
 *
 * <p>The filter model has three axes and they must not fight: 时间 (all / 7 days / this month),
 * 引擎 (all / DMD / OpenCV) and 调试图 (hidden / shown). Before this, time was three always-visible
 * chips taking a whole row even though one of them was always selected and the two others rarely
 * used. Time is now a single collapsed pill like AniMeKo's sort control: it shows the current
 * choice, and tapping it reveals the options.
 *
 * <p>Engine grouping reads the tag written into the filename ({@code pano_<time>_dmd.jpg}) rather
 * than a sidecar index, so it survives the user copying files around with a file manager.
 */
final class AlbumPage {

    private static final String[] TIME_LABELS = {"全部", "最近 7 天", "本月"};
    private static final String[] ENGINE_LABELS = {"全部引擎", "DMD", "OpenCV"};
    private static final String[] ENGINE_TAGS = {
            PanoramaStore.ENGINE_UNKNOWN, PanoramaStore.ENGINE_DMD, PanoramaStore.ENGINE_CV
    };

    private final Context c;
    private final MainActivity host;

    private FilterPill timePill;
    private FilterPill enginePill;
    private LinearLayout timeOptions;
    private LinearLayout engineOptions;
    private GridView grid;
    private LinearLayout emptyBox;
    private TextView countLabel;
    private LinearLayout debugSection;
    private TextView debugLabel;
    private GridView debugGrid;
    private FrameLayout viewBtn;
    private final List<File> shown = new ArrayList<>();
    private final List<File> debugShown = new ArrayList<>();

    private int timeFilter = 0;
    private int engineFilter = 0;
    private boolean showDebug;

    AlbumPage(Context context, MainActivity host) {
        this.c = context;
        this.host = host;
    }

    View build() {
        LinearLayout root = W.column(c);
        root.setPadding(0, T.dp(c, 12), 0, T.dp(c, 96));

        LinearLayout header = W.row(c);
        header.setPadding(T.dp(c, T.PAGE_PAD), 0, T.dp(c, T.PAGE_PAD), 0);
        LinearLayout titles = W.column(c);
        titles.addView(W.display(c, "作品"));
        countLabel = W.text(c, "", T.TS_CAPTION, T.TEXT_2);
        countLabel.setPadding(0, T.dp(c, 2), 0, 0);
        titles.addView(countLabel);
        header.addView(titles, W.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        FrameLayout importBtn = W.iconButton(c, Glyph.Kind.IMPORT, 48, 21, new Runnable() {
            @Override
            public void run() {
                host.chooseImport();
            }
        });
        header.addView(importBtn);
        // View switch, like Explorer's Details/Large icons: the same 37 panoramas read very
        // differently as thumbnails or as full-width strips, and neither is right all the time.
        viewBtn = W.iconButton(c,
                Prefs.albumList(c) ? Glyph.Kind.GRID : Glyph.Kind.LIST, 48, 21, new Runnable() {
                    @Override
                    public void run() {
                        toggleView();
                    }
                });
        header.addView(viewBtn);
        root.addView(header);
        root.addView(W.spacer(c, 14));

        // ---- filter row: two collapsed pills, each expanding its own option row
        LinearLayout filters = W.row(c);
        filters.setPadding(T.dp(c, T.PAGE_PAD), 0, T.dp(c, T.PAGE_PAD), 0);

        timePill = new FilterPill(c, TIME_LABELS[timeFilter]);
        timePill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleOptions(timeOptions, engineOptions, timePill, enginePill);
            }
        });
        filters.addView(timePill, W.margin(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, T.dp(c, 8), 0));

        enginePill = new FilterPill(c, ENGINE_LABELS[engineFilter]);
        enginePill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleOptions(engineOptions, timeOptions, enginePill, timePill);
            }
        });
        filters.addView(enginePill);
        root.addView(filters);

        // Option rows stay in the layout but collapsed, so opening one does not reflow the grid.
        timeOptions = buildOptionRow(TIME_LABELS, new OnPick() {
            @Override
            public void onPick(int index) {
                timeFilter = index;
                timePill.setText(TIME_LABELS[index]);
                closeOptions(timeOptions, timePill);
                refresh();
            }
        });
        root.addView(timeOptions, marginTop(8));

        engineOptions = buildOptionRow(ENGINE_LABELS, new OnPick() {
            @Override
            public void onPick(int index) {
                engineFilter = index;
                enginePill.setText(ENGINE_LABELS[index]);
                closeOptions(engineOptions, enginePill);
                refresh();
            }
        });
        root.addView(engineOptions, marginTop(8));

        root.addView(W.spacer(c, 12));

        FrameLayout body = new FrameLayout(c);
        root.addView(body, W.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        grid = new GridView(c);
        // Columns come from the saved view mode: 1 = full-width strip per panorama, 3 = square
        // thumbnails. See applyView, which owns the whole switch.
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(T.dp(c, 8));
        grid.setVerticalSpacing(T.dp(c, 8));
        grid.setPadding(T.dp(c, T.PAGE_PAD), 0, T.dp(c, T.PAGE_PAD), T.dp(c, 12));
        grid.setClipToPadding(false);
        grid.setVerticalScrollBarEnabled(false);
        grid.setOverScrollMode(View.OVER_SCROLL_NEVER);
        grid.setAdapter(new Adapter(shown, false));
        grid.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (position < shown.size()) {
                    host.openViewer(shown.get(position));
                }
            }
        });
        grid.setOnItemLongClickListener(new android.widget.AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(android.widget.AdapterView<?> parent, View view,
                                           int position, long id) {
                if (position < shown.size()) {
                    showActions(shown.get(position));
                    return true;
                }
                return false;
            }
        });
        body.addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        emptyBox = W.empty(c, Glyph.Kind.ALBUM, "还没有作品",
                "拍摄一张全景，或从相册导入一张宽幅图片");
        ActionButton emptyAction = W.action(c, "导入图片", W.Style.PRIMARY);
        emptyAction.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                W.press(v);
                host.chooseImport();
            }
        });
        emptyBox.addView(emptyAction, W.margin(T.dp(c, 160), ViewGroup.LayoutParams.WRAP_CONTENT,
                0, T.dp(c, 18), 0, 0));
        FrameLayout.LayoutParams ep = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        ep.setMargins(T.dp(c, 28), 0, T.dp(c, 28), 0);
        body.addView(emptyBox, ep);

        // ---- debug drawer: its own section below the works, collapsed by default
        debugSection = W.column(c);
        debugSection.setPadding(T.dp(c, T.PAGE_PAD), T.dp(c, 8), T.dp(c, T.PAGE_PAD), 0);
        LinearLayout debugHead = W.row(c);
        debugHead.setClickable(true);
        debugLabel = W.medium(c, "调试图", T.TS_SECTION, T.TEXT_2);
        debugHead.addView(debugLabel, W.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final Glyph debugChevron = new Glyph(c, Glyph.Kind.CHEVRON, T.TEXT_2);
        debugHead.addView(debugChevron);
        debugHead.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDebug = !showDebug;
                debugChevron.animate().rotation(showDebug ? 90f : 0f).setDuration(140).start();
                debugGrid.setVisibility(showDebug ? View.VISIBLE : View.GONE);
                refreshDebug();
            }
        });
        debugSection.addView(debugHead);
        debugGrid = new GridView(c);
        debugGrid.setNumColumns(4);
        debugGrid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        debugGrid.setHorizontalSpacing(T.dp(c, 6));
        debugGrid.setVerticalSpacing(T.dp(c, 6));
        debugGrid.setVerticalScrollBarEnabled(false);
        debugGrid.setVisibility(View.GONE);
        debugGrid.setAdapter(new Adapter(debugShown, true));
        debugGrid.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (position < debugShown.size()) {
                    host.openViewer(debugShown.get(position));
                }
            }
        });
        debugSection.addView(debugGrid);
        root.addView(debugSection);

        // applyView sets the columns and calls refresh itself.
        applyView();
        return root;
    }

    private interface OnPick {
        void onPick(int index);
    }

    private LinearLayout buildOptionRow(String[] labels, final OnPick onPick) {
        LinearLayout row = W.row(c);
        row.setVisibility(View.GONE);
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            Chip chip = W.chip(c, labels[i], false, new Runnable() {
                @Override
                public void run() {
                    onPick.onPick(index);
                }
            });
            row.addView(chip, W.margin(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, T.dp(c, 8), 0));
        }
        return row;
    }

    /** One filter opens, the other closes - two open rows would be a menu, not a filter. */
    private void toggleOptions(LinearLayout open, LinearLayout close, FilterPill openPill, FilterPill closePill) {
        boolean willOpen = open.getVisibility() != View.VISIBLE;
        open.setVisibility(willOpen ? View.VISIBLE : View.GONE);
        openPill.setOpen(willOpen);
        closeOptions(close, closePill);
    }

    private void closeOptions(LinearLayout row, FilterPill pill) {
        row.setVisibility(View.GONE);
        pill.setOpen(false);
    }

    private LinearLayout.LayoutParams marginTop(int dp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(T.dp(c, T.PAGE_PAD), T.dp(c, dp), T.dp(c, T.PAGE_PAD), 0);
        return params;
    }

    /**
     * Flips between the strip list and the square grid, then re-renders.
     *
     * <p>A GridView cannot change its column count and cell layout in place: the recycled
     * convertViews were measured for the old shape. Rebuilding the adapter is what Explorer-style
     * switching effectively does, and it keeps the scroll position irrelevant - the two layouts
     * have no meaningful row correspondence anyway.
     */
    private void toggleView() {
        Prefs.albumList(c, !Prefs.albumList(c));
        applyView();
    }

    private void applyView() {
        boolean list = Prefs.albumList(c);
        if (grid != null) {
            grid.setNumColumns(list ? 1 : 3);
            grid.setAdapter(new Adapter(shown, false));
        }
        if (debugGrid != null) {
            debugGrid.setNumColumns(list ? 2 : 4);
            debugGrid.setAdapter(new Adapter(debugShown, true));
        }
        if (viewBtn != null && viewBtn.getChildCount() > 0
                && viewBtn.getChildAt(0) instanceof Glyph) {
            // The button shows the layout you will get, not the one you are in - same convention
            // as Explorer's view buttons and every camera/phone gallery.
            ((Glyph) viewBtn.getChildAt(0)).kind(list ? Glyph.Kind.GRID : Glyph.Kind.LIST);
        }
        refresh();
    }

    void refresh() {
        if (grid == null) {
            return;
        }
        List<File> all = PanoramaStore.listWorks(c);
        long now = System.currentTimeMillis();
        long window = timeFilter == 1 ? 7L * 24 * 3600 * 1000
                : timeFilter == 2 ? 31L * 24 * 3600 * 1000 : 0L;
        String wantedEngine = ENGINE_TAGS[engineFilter];
        shown.clear();
        for (File f : all) {
            if (window != 0L && now - f.lastModified() > window) {
                continue;
            }
            if (!wantedEngine.isEmpty() && !wantedEngine.equals(PanoramaStore.engineTagOf(f))) {
                continue;
            }
            shown.add(f);
        }
        ((Adapter) grid.getAdapter()).notifyDataSetChanged();
        countLabel.setText(shown.isEmpty() ? "本地作品 · 空" : "本地作品 · " + shown.size() + " 张");
        emptyBox.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
        grid.setVisibility(shown.isEmpty() ? View.GONE : View.VISIBLE);
        refreshDebug();
    }

    private void refreshDebug() {
        if (debugGrid == null) {
            return;
        }
        debugShown.clear();
        debugShown.addAll(PanoramaStore.listDebugImages(c));
        ((Adapter) debugGrid.getAdapter()).notifyDataSetChanged();
        debugLabel.setText(debugShown.isEmpty()
                ? "调试图 · 无"
                : "调试图 · " + debugShown.size() + " 张");
        debugGrid.setVisibility(showDebug && !debugShown.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void showActions(final File file) {
        LinearLayout content = W.column(c);
        content.addView(W.rowItem(c, Glyph.Kind.SAVE, "保存到系统相册", null, true,
                new Runnable() {
                    @Override
                    public void run() {
                        try {
                            PanoramaStore.saveToGallery(c, file);
                            Toast.makeText(c, "已保存到相册 / Pictures / MoisPanoLite",
                                    Toast.LENGTH_LONG).show();
                        } catch (Exception e) {
                            Toast.makeText(c, "保存失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    }
                }));
        content.addView(W.divider(c));
        content.addView(W.rowItem(c, Glyph.Kind.SHARE, "分享", null, true,
                new Runnable() {
                    @Override
                    public void run() {
                        host.shareFile(file);
                    }
                }));
        content.addView(W.divider(c));
        content.addView(W.rowItem(c, Glyph.Kind.DELETE, "删除作品", HomePage.niceName(file), false,
                new Runnable() {
                    @Override
                    public void run() {
                        confirmDelete(file);
                    }
                }));
        GlassSheet.show(host, "作品操作", content);
    }

    private void confirmDelete(final File file) {
        LinearLayout content = W.column(c);
        content.addView(W.text(c, "删除后无法恢复，原始文件会从本地作品目录移除。",
                T.TS_BODY, T.TEXT_2));
        content.addView(W.spacer(c, 16));
        LinearLayout actions = W.row(c);
        ActionButton cancel = W.action(c, "取消", W.Style.GLASS);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                W.press(v);
                host.dismissSheets();
            }
        });
        actions.addView(cancel, W.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ActionButton ok = W.action(c, "删除", W.Style.DANGER);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                W.press(v);
                if (file.delete()) {
                    hotReload();
                    Toast.makeText(c, "已删除", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(c, "删除失败", Toast.LENGTH_SHORT).show();
                }
                host.dismissSheets();
            }
        });
        LinearLayout.LayoutParams okParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        okParams.setMargins(T.dp(c, 8), 0, 0, 0);
        actions.addView(ok, okParams);
        content.addView(actions);
        GlassSheet.show(host, "删除作品", content);
    }

    private void hotReload() {
        refresh();
        host.refreshAll();
    }

    private final class Adapter extends BaseAdapter {
        private final List<File> data;
        private final boolean debug;

        Adapter(List<File> data, boolean debug) {
            this.data = data;
            this.debug = debug;
        }

        @Override
        public int getCount() {
            return data.size();
        }

        @Override
        public Object getItem(int position) {
            return data.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            FrameLayout holder;
            Cell cell;
            if (convertView instanceof FrameLayout && convertView.getTag() instanceof Cell) {
                holder = (FrameLayout) convertView;
                cell = (Cell) convertView.getTag();
            } else {
                holder = new SquareFrame(c);
                holder.setBackground(Glass.card(c, T.R_ITEM));
                holder.setClipToOutline(true);
                ImageView image = new ImageView(c);
                // Both modes show the whole panorama; they differ in how much room it gets.
                // CENTER_CROP was wrong in both: it sliced a thin middle band out of a 2:1 image
                // and the thumbnail stopped identifying which shot it was.
                image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                holder.addView(image, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                TextView tag = W.medium(c, "", 11, T.TEXT);
                tag.setBackground(Glass.rounded(c, 0x6605070A, 99));
                tag.setPadding(T.dp(c, 6), T.dp(c, 2), T.dp(c, 6), T.dp(c, 2));
                FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM | Gravity.START);
                tp.setMargins(T.dp(c, 6), 0, 0, T.dp(c, 6));
                holder.addView(tag, tp);
                cell = new Cell((SquareFrame) holder, image, tag);
                holder.setTag(cell);
                convertView = holder;
            }
            File file = data.get(position);
            boolean listMode = Prefs.albumList(c) && !debug;
            cell.frame.listMode = listMode;
            // List rows show the whole picture; grid cells fill their square the way a file
            // manager's thumbnails do, otherwise a 5:1 strip floats in a mostly empty tile.
            cell.image.setScaleType(listMode
                    ? ImageView.ScaleType.FIT_CENTER
                    : ImageView.ScaleType.CENTER_CROP);
            if (listMode) {
                // Size the row to the picture that will be drawn, not to the file: the thumbnail
                // has its empty latitude bands trimmed, so the file's own 2:1 would leave a fat
                // empty strip above and below the content.
                cell.frame.aspect = Thumbs.contentAspectOf(file);
            }
            holder.requestLayout();
            if (listMode) {
                // Ask for the row's real pixel shape, not a fixed 720x360: the decoder's sample
                // size is a power of two, so an undersized request round-trips to a smaller
                // bitmap and FIT_CENTER letterboxes it inside the row.
                int px = c.getResources().getDisplayMetrics().widthPixels
                        - T.dp(c, 2 * T.PAGE_PAD);
                Thumbs.load(file, px, px / 2, cell.image, true);
            } else {
                // Grid cells get the same treatment: a square cell holding a 2:1 image with 60%
                // black latitude leaves the picture as a thin band in a black frame.
                Thumbs.load(file, debug ? 240 : 360, debug ? 240 : 360, cell.image, !debug);
            }
            if (debug) {
                cell.date.setText("调试");
                cell.date.setVisibility(View.VISIBLE);
            } else {
                // The badge carries what the grid cannot show: which engine made this one.
                String engine = PanoramaStore.engineTagOf(file);
                cell.date.setText(engine.isEmpty() ? "未标注"
                        : PanoramaStore.ENGINE_DMD.equals(engine) ? "DMD" : "CV");
                cell.date.setVisibility(View.VISIBLE);
            }
            return convertView;
        }

        /**
         * One cell. List mode: full-width row sized to the picture's own aspect. Grid mode:
         * square thumbnail, the shape the 2:1 image letterboxes into least badly.
         */
        private final class SquareFrame extends FrameLayout {
            /** Set by getView before measuring. */
            boolean listMode = true;
            /** Picture aspect, used only in list mode. 0 falls back to a plain 2:1 row. */
            float aspect;

            SquareFrame(Context context) {
                super(context);
            }

            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                int width = View.MeasureSpec.getSize(widthSpec);
                int height;
                if (listMode) {
                    float used = aspect;
                    if (used < 1.2f) {
                        used = 2f;
                    } else if (used > 8f) {
                        used = 8f;
                    }
                    height = Math.max(T.dp(getContext(), 90), Math.round(width / used));
                } else {
                    // Square: 2:1 artwork fills the width and leaves symmetric bands top and
                    // bottom, which reads as framing rather than as a bug.
                    height = width;
                }
                super.onMeasure(widthSpec,
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            }
        }

        private final class Cell {
            final ImageView image;
            final TextView date;
            /** The row container, kept so getView can hand it the picture's aspect before layout. */
            final SquareFrame frame;

            Cell(SquareFrame frame, ImageView image, TextView date) {
                this.frame = frame;
                this.image = image;
                this.date = date;
            }
        }
    }
}
