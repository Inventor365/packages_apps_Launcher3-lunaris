/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3;

import static com.android.launcher3.LauncherSettings.Favorites.CONTAINER_DESKTOP;
import static com.android.launcher3.LauncherSettings.Favorites.CONTAINER_HOTSEAT;

import android.animation.AnimatorSet;
import android.graphics.Point;
import android.text.TextUtils;
import android.util.Pair;
import android.view.View;
import android.widget.Toast;

import com.android.launcher3.apppairs.AppPairIcon;
import com.android.launcher3.celllayout.CellLayoutLayoutParams;
import com.android.launcher3.folder.Folder;
import com.android.launcher3.folder.FolderIcon;
import com.android.launcher3.model.ModelWriter;
import com.android.launcher3.model.data.FolderInfo;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.util.GridOccupancy;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class FolderUngrouper {
    private static final int SHIFT_DURATION = 519;

    private FolderUngrouper() {
    }

    public static void ungroup(Launcher launcher, FolderIcon folderIcon) {
        if (LauncherPrefs.WORKSPACE_LOCK.get(launcher)) {
            Toast.makeText(launcher, R.string.settings_lock_layout_summary_on,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        FolderInfo info = folderIcon.mInfo;
        Workspace<?> workspace = launcher.getWorkspace();
        CellLayout source = parentLayout(folderIcon);
        if (info == null || info.id == ItemInfo.NO_ID || info.getContents().isEmpty()
                || source == null || launcher.isWorkspaceLocked()
                || (!launcher.isInState(LauncherState.NORMAL)
                        && !launcher.isInState(LauncherState.EDIT_MODE))
                || launcher.getDragController().isDragging()
                || !folderIcon.getFolder().isReadyForBatchEdit()) {
            return;
        }
        boolean inHotseat = source == launcher.getHotseat();
        if (inHotseat ? info.container != CONTAINER_HOTSEAT
                : info.container != CONTAINER_DESKTOP || workspace.indexOfChild(source) < 0) {
            return;
        }
        ArrayList<ItemInfo> items = new ArrayList<>(info.getContents());
        items.sort(Folder.ITEM_POS_COMPARATOR);
        for (ItemInfo item : items) {
            if (item.id == ItemInfo.NO_ID || item.container != info.id
                    || !FolderInfo.willAcceptItemType(item.itemType)) {
                return;
            }
        }
        String name = TextUtils.isEmpty(info.title)
                ? launcher.getString(R.string.batch_edit_default_folder_name)
                : info.title.toString();
        CellLayout target = inHotseat
                ? (CellLayout) workspace.getPageAt(workspace.getNextPage()) : source;
        boolean done = target != null
                && ungroupInPage(launcher, workspace, folderIcon, source, target, items);
        if (!done) {
            done = new WorkspaceFolderActions(launcher, workspace).ungroupAcrossPages(folderIcon);
        }
        if (done) {
            workspace.getBatchEditor().refreshIcons();
            workspace.announceForAccessibility(
                    launcher.getString(R.string.batch_edit_folder_ungrouped, name));
        }
    }

    private static boolean ungroupInPage(Launcher launcher, Workspace<?> workspace,
            FolderIcon folderIcon, CellLayout source, CellLayout target,
            ArrayList<ItemInfo> items) {
        int countX = target.getCountX();
        int countY = target.getCountY();
        int boundary = target instanceof MultipageCellLayout ? countX / 2 : 0;
        Comparator<Point> order = Comparator
                .<Point>comparingInt(p -> boundary > 0 && p.x >= boundary ? 1 : 0)
                .thenComparingInt(p -> p.y)
                .thenComparingInt(p -> p.x);

        GridOccupancy occupied = new GridOccupancy(countX, countY);
        target.getOccupied().copyTo(occupied);
        Point folderCell = null;
        if (source == target) {
            CellLayoutLayoutParams lp = (CellLayoutLayoutParams) folderIcon.getLayoutParams();
            occupied.markCells(lp.getCellX(), lp.getCellY(), lp.cellHSpan, lp.cellVSpan, false);
            folderCell = new Point(lp.getCellX(), lp.getCellY());
        }
        ArrayList<Point> empty = new ArrayList<>();
        for (int x = 0; x < countX; x++) {
            for (int y = 0; y < countY; y++) {
                if (!occupied.cells[x][y]) empty.add(new Point(x, y));
            }
        }
        empty.sort(order);
        int count = items.size();
        if (count > empty.size()) return false;

        ArrayList<View> shifted = new ArrayList<>();
        ArrayList<Point> shiftTargets = new ArrayList<>();
        List<Point> slots;
        if (folderCell == null) {
            slots = empty.subList(0, count);
        } else {
            int index = empty.indexOf(folderCell);
            ArrayDeque<Point> window = new ArrayDeque<>();
            window.add(folderCell);
            int next = index + 1;
            int previous = index - 1;
            while (window.size() < count) {
                if (next < empty.size()) {
                    window.addLast(empty.get(next++));
                } else {
                    window.addFirst(empty.get(previous--));
                }
            }
            Point first = window.getFirst();
            Point last = window.getLast();
            ArrayList<View> before = new ArrayList<>();
            ArrayList<View> after = new ArrayList<>();
            ShortcutAndWidgetContainer children = target.getShortcutsAndWidgets();
            for (int i = 0; i < children.getChildCount(); i++) {
                View child = children.getChildAt(i);
                if (child == folderIcon || !isShiftable(child)) continue;
                Point cell = cellOf(child);
                if (order.compare(first, cell) < 0 && order.compare(cell, folderCell) < 0) {
                    before.add(child);
                } else if (order.compare(folderCell, cell) < 0 && order.compare(cell, last) < 0) {
                    after.add(child);
                }
            }
            Comparator<View> viewOrder = Comparator.comparing(FolderUngrouper::cellOf, order);
            before.sort(viewOrder);
            after.sort(viewOrder);
            ArrayList<Point> cells = new ArrayList<>(window);
            for (View view : before) cells.add(cellOf(view));
            for (View view : after) cells.add(cellOf(view));
            cells.sort(order);
            for (int i = 0; i < before.size(); i++) {
                shifted.add(before.get(i));
                shiftTargets.add(cells.get(i));
            }
            for (int i = 0; i < after.size(); i++) {
                shifted.add(after.get(after.size() - 1 - i));
                shiftTargets.add(cells.get(cells.size() - 1 - i));
            }
            slots = cells.subList(before.size(), before.size() + count);
        }

        ArrayList<Pair<ItemInfo, View>> views = new ArrayList<>(count);
        for (ItemInfo item : items) {
            View view = launcher.getItemInflater().inflateItem(item, target, CONTAINER_DESKTOP);
            if (view == null) return false;
            views.add(Pair.create(item, view));
        }

        if (Workspace.EXTRA_EMPTY_SCREEN_IDS.contains(workspace.getCellLayoutId(target))) {
            workspace.commitExtraEmptyScreens();
        }
        int screenId = workspace.getCellLayoutId(target);
        FolderInfo info = folderIcon.mInfo;
        ModelWriter writer = launcher.getModelWriter();
        workspace.removeWorkspaceItem(folderIcon);
        info.getContents().clear();

        for (View view : shifted) {
            target.markCellsAsUnoccupiedForView(view);
        }
        for (int i = 0; i < shifted.size(); i++) {
            View view = shifted.get(i);
            Point cell = shiftTargets.get(i);
            target.animateChildToPosition(view, cell.x, cell.y, SHIFT_DURATION, 0, true, false);
            ItemInfo item = (ItemInfo) view.getTag();
            writer.modifyItemInDatabase(item, CONTAINER_DESKTOP, screenId, cell.x, cell.y,
                    item.spanX, item.spanY);
        }
        for (View view : shifted) {
            target.markCellsAsOccupiedForView(view);
        }

        for (int i = 0; i < count; i++) {
            ItemInfo item = items.get(i);
            Point cell = slots.get(i);
            writer.updateItemInfoProps(item, CONTAINER_DESKTOP, screenId, cell.x, cell.y);
            item.rank = 0;
        }
        writer.ungroupFolderInDatabase(info, items);
        launcher.bindInflatedItems(views, new AnimatorSet());
        return true;
    }

    private static boolean isShiftable(View view) {
        if (!(view instanceof BubbleTextView) && !(view instanceof FolderIcon)
                && !(view instanceof AppPairIcon)) {
            return false;
        }
        return view.getTag() instanceof ItemInfo
                && view.getLayoutParams() instanceof CellLayoutLayoutParams lp
                && lp.cellHSpan == 1 && lp.cellVSpan == 1;
    }

    private static Point cellOf(View view) {
        CellLayoutLayoutParams lp = (CellLayoutLayoutParams) view.getLayoutParams();
        return new Point(lp.getCellX(), lp.getCellY());
    }

    private static CellLayout parentLayout(View view) {
        return view.getParent() instanceof ShortcutAndWidgetContainer container
                && container.getParent() instanceof CellLayout layout ? layout : null;
    }
}
