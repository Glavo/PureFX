/*
 * Copyright (c) 2026 Glavo
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation. Glavo designates this
 * particular file as subject to the "Classpath" exception as provided
 * in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package javafx.scene.web;

import java.util.Date;
import javafx.beans.property.*;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/// Tracks successfully loaded documents in this engine.
public final class WebHistory {
    private final WebEngine engine;
    private final ObservableList<Entry> entries = FXCollections.observableArrayList();
    private final ObservableList<Entry> view = FXCollections.unmodifiableObservableList(entries);
    private final ReadOnlyIntegerWrapper index = new ReadOnlyIntegerWrapper(this, "currentIndex", -1);
    private final IntegerProperty maxSize = new SimpleIntegerProperty(this, "maxSize", 100) {
        @Override public void set(int size) {
            if (size < 0) throw new IllegalArgumentException("Negative history size");
            super.set(size);
        }

        @Override protected void invalidated() { trim(); }
    };

    WebHistory(WebEngine engine) { this.engine = engine; }

    public final class Entry {
        private final WebEngine.Page page;
        private final ReadOnlyObjectWrapper<String> title = new ReadOnlyObjectWrapper<>(this, "title");
        private final ReadOnlyObjectWrapper<Date> date = new ReadOnlyObjectWrapper<>(this, "lastVisitedDate");

        private Entry(WebEngine.Page page) { this.page = page; }

        public String getUrl() { return page.url(); }
        public String getTitle() { return title.get(); }
        public ReadOnlyObjectProperty<String> titleProperty() { return title.getReadOnlyProperty(); }
        public Date getLastVisitedDate() { return date.get(); }
        public ReadOnlyObjectProperty<Date> lastVisitedDateProperty() { return date.getReadOnlyProperty(); }
        @Override public String toString() { return "[url: " + getUrl() + ", title: " + getTitle() + "]"; }
    }

    public ReadOnlyIntegerProperty currentIndexProperty() { return index.getReadOnlyProperty(); }
    public int getCurrentIndex() { return index.get(); }
    public IntegerProperty maxSizeProperty() { return maxSize; }
    public void setMaxSize(int value) { maxSize.set(value); }
    public int getMaxSize() { return maxSize.get(); }
    public ObservableList<Entry> getEntries() { return view; }

    public void go(int offset) throws IndexOutOfBoundsException {
        if (offset == 0) return;
        Entry entry = entries.get(index.get() + offset);
        engine.navigate(entry.page, entry);
    }

    Entry current() { return index.get() < 0 ? null : entries.get(index.get()); }

    void commit(WebEngine.Page page, Entry target, String title) {
        if (getMaxSize() <= 0) return;
        if (target == null || !entries.contains(target)) {
            entries.remove(index.get() + 1, entries.size());
            target = new Entry(page);
            entries.add(target);
        }
        target.date.set(new Date());
        target.title.set(title);
        index.set(entries.indexOf(target));
        trim();
    }

    void updateTitle(String value) {
        if (current() != null) current().title.set(value);
    }

    private void trim() {
        int excess = entries.size() - Math.max(0, getMaxSize());
        if (excess <= 0) return;
        int before = Math.min(excess, Math.max(0, index.get()));
        entries.remove(0, before);
        entries.remove(entries.size() - excess + before, entries.size());
        index.set(entries.isEmpty() ? -1 : index.get() - before);
    }
}
