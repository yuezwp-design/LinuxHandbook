package com.yuez.linuxzs;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;

// 命令卡片行：分类瓷砖 + 名称/别名 + 描述两行 + usage 行 + 等级/分类 + 收藏星标
// ViewHolder 复用：滚动只更新文本/图标/可见性，不再每行新建 ~15 个 View
final class CmdAdapter extends BaseAdapter {
    interface Listener {
        void onOpen(Cmd c);
        void onFavChanged(Cmd c);
    }
    private final Context ctx;
    private final List<Cmd> items;
    private final Listener listener;

    CmdAdapter(Context ctx, List<Cmd> items, Listener listener) {
        this.ctx = ctx;
        this.items = items;
        this.listener = listener;
    }

    @Override public int getCount() { return items == null ? 0 : items.size(); }
    @Override public Cmd getItem(int i) {
        return items == null || i < 0 || i >= items.size() ? null : items.get(i);
    }
    @Override public long getItemId(int i) { return i; }

    private static final class Holder {
        LinearLayout card;
        FrameLayout tileWrap, tile, badge, starBox;
        IconView tileIcon, star;
        TextView name, alias, desc, usage, pill, cat;
        Cmd cmd;
    }

    private Holder create() {
        Holder h = new Holder();
        h.card = Ui.hbox(ctx);
        h.card.setGravity(Gravity.TOP);
        h.card.setPadding(Ui.dp(12), Ui.dp(11), Ui.dp(6), Ui.dp(11));
        Ui.cardBg(h.card, Ui.R_CARD);
        Ui.pressable(h.card);

        h.tileWrap = Ui.catTile(ctx, "", 42, 20f, false);
        h.tile = (FrameLayout) h.tileWrap.getChildAt(0);
        h.tileIcon = (IconView) h.tile.getChildAt(0);
        h.badge = h.tileWrap.getChildCount() > 1
                ? (FrameLayout) h.tileWrap.getChildAt(1) : null;
        h.card.addView(h.tileWrap, Ui.lp(Ui.dp(49), Ui.dp(49)));

        LinearLayout mid = Ui.vbox(ctx);
        LinearLayout nameRow = Ui.hbox(ctx);
        h.name = Ui.mono(ctx, "", 18f, Theme.text, true);
        h.name.setSingleLine(true);
        nameRow.addView(h.name, Ui.lp(-2, -2));
        h.alias = Ui.mono(ctx, "", 12f, Theme.hint, false);
        h.alias.setSingleLine(true);
        Ui.ellipsize(h.alias, 1);
        nameRow.addView(h.alias, Ui.lpmw(0, -2, 1, 8, 0, 0, 0));
        mid.addView(nameRow, Ui.lp(-1, -2));
        h.desc = Ui.tv(ctx, "", 13f, Theme.sub);
        Ui.ellipsize(h.desc, 2);
        Ui.lineHeight(h.desc, 1.3f);
        mid.addView(h.desc, Ui.lpm(-1, -2, 0, 3, 0, 0));
        h.usage = Ui.mono(ctx, "", 12f, Theme.tipFg, false);
        h.usage.setSingleLine(true);
        Ui.ellipsize(h.usage, 1);
        // 窄屏/大字体下用法行先缩字号再省略，避免只剩半截
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            h.usage.setAutoSizeTextTypeUniformWithConfiguration(
                    10, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        h.usage.setPadding(Ui.dp(8), Ui.dp(5), Ui.dp(8), Ui.dp(5));
        h.usage.setBackground(Ui.round(Theme.primarySoft, 8));
        mid.addView(h.usage, Ui.lpm(-1, -2, 0, 7, 0, 0));
        LinearLayout tags = Ui.hbox(ctx);
        h.pill = Ui.pill(ctx, "", Theme.tipFg, Theme.tipBg);
        h.pill.setPadding(Ui.dp(7), Ui.dp(2), Ui.dp(7), Ui.dp(2));
        tags.addView(h.pill, Ui.lp(-2, -2));
        h.cat = Ui.tv(ctx, "", 12f, Theme.hint);
        h.cat.setSingleLine(true);
        tags.addView(h.cat, Ui.lpm(-2, -2, 8, 0, 0, 0));
        mid.addView(tags, Ui.lpm(-1, -2, 0, 7, 0, 0));
        h.card.addView(mid, Ui.lpmw(0, -2, 1, 10, 0, 0, 0));

        h.starBox = new FrameLayout(ctx);
        h.starBox.setClickable(true);
        h.star = Ui.icon(ctx, "star", Theme.hint, Ui.ICON);
        FrameLayout.LayoutParams starP =
                new FrameLayout.LayoutParams(Ui.dp(Ui.ICON), Ui.dp(Ui.ICON));
        starP.gravity = Gravity.CENTER;
        h.starBox.addView(h.star, starP);
        h.starBox.setOnClickListener(v -> {
            Cmd c = h.cmd;
            if (c == null) return;
            boolean now = !Data.isFav(c.name);
            Data.setFav(c.name, now);
            Ui.toast(ctx, now ? "已收藏 " + c.name : "已取消收藏");
            h.star.setIcon(now ? "starFill" : "star",
                    now ? Theme.star : Theme.hint);
            h.starBox.setContentDescription(now ? "取消收藏" : "收藏");
            if (listener != null) listener.onFavChanged(c);
        });
        h.card.addView(h.starBox, Ui.lp(Ui.dp(44), Ui.dp(44)));
        h.card.setOnClickListener(v -> {
            if (listener != null && h.cmd != null) listener.onOpen(h.cmd);
        });
        h.card.setOnLongClickListener(v -> {
            if (h.cmd != null) Ui.copy(ctx, h.cmd.name, "已复制：" + h.cmd.name);
            return true;
        });
        return h;
    }

    @Override public View getView(int pos, View convert, ViewGroup parent) {
        Cmd c = items.get(pos);
        Holder h;
        LinearLayout wrap;
        if (convert != null && convert.getTag() instanceof Holder) {
            wrap = (LinearLayout) convert;
            h = (Holder) convert.getTag();
        } else {
            h = create();
            wrap = Ui.vbox(ctx);
            wrap.setPadding(Ui.dp(14), Ui.dp(5), Ui.dp(14), Ui.dp(5));
            wrap.addView(h.card, Ui.lp(-1, -2));
            wrap.setTag(h);
        }
        h.cmd = c;
        h.tile.setBackground(Ui.round(Ui.catSoft(c.cat), 13));
        h.tileIcon.setIcon(Ui.catIcon(c.cat), Ui.catFg(c.cat));
        if (h.badge != null) {
            h.badge.setVisibility(Data.isLearned(c.name)
                    ? View.VISIBLE : View.GONE);
        }
        h.name.setText(c.name);
        if (c.alias.isEmpty()) {
            h.alias.setVisibility(View.GONE);
        } else {
            h.alias.setVisibility(View.VISIBLE);
            h.alias.setText(c.alias.replace(",", ", "));
        }
        h.desc.setText(c.desc);
        if (c.usage.isEmpty()) {
            h.usage.setVisibility(View.GONE);
        } else {
            h.usage.setVisibility(View.VISIBLE);
            h.usage.setText(c.usage);
        }
        boolean basic = "基础".equals(c.level);
        h.pill.setText(c.level);
        h.pill.setTextColor(basic ? Theme.tipFg : Theme.chipText);
        h.pill.setBackground(Ui.round(basic ? Theme.tipBg : Theme.chip, 6));
        h.cat.setText(c.cat);
        boolean fav = Data.isFav(c.name);
        h.star.setIcon(fav ? "starFill" : "star",
                fav ? Theme.star : Theme.hint);
        h.starBox.setContentDescription(fav ? "取消收藏" : "收藏");
        return wrap;
    }
}
