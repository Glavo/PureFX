/*
 * Copyright (c) 2010, 2024, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 */

package javafx.scene.web;

import javafx.concurrent.Worker;
import javafx.print.PrinterJob;
import javafx.scene.control.Button;
import javafx.scene.control.SkinBase;
import javafx.scene.control.ToolBar;
import javafx.scene.layout.BorderPane;

/// HTML editing through the browser's contenteditable implementation.
public class HTMLEditorSkin extends SkinBase<HTMLEditor> {
    private final WebView view = new WebView();
    private String content;

    public HTMLEditorSkin(HTMLEditor control) {
        super(control);
        var toolbar = new ToolBar();
        for (Command command : new Command[]{Command.BOLD, Command.ITALIC, Command.UNDERLINE,
                Command.BULLETS, Command.NUMBERS, Command.INDENT, Command.OUTDENT}) {
            Button button = new Button(command.getCommand());
            button.setFocusTraversable(false);
            button.setOnAction(e -> performCommand(command));
            toolbar.getItems().add(button);
        }
        getChildren().add(new BorderPane(view, toolbar, null, null, null));
        setHTMLText("<html><body contenteditable='true'></body></html>");
    }

    @Override protected void layoutChildren(double x, double y, double width, double height) {
        getChildren().getFirst().resizeRelocate(x, y, width, height);
    }

    public void performCommand(Command command) {
        view.requestFocus();
        view.getEngine().executeScript("document.execCommand('" + command.getCommand() + "',false,null)");
    }

    String getHTMLText() {
        if (view.getEngine().getLoadWorker().getState() == Worker.State.SUCCEEDED) {
            Object html = view.getEngine().executeScript("document.documentElement.outerHTML");
            if (html instanceof String text) content = text;
        }
        return content;
    }

    void setHTMLText(String html) {
        content = html;
        view.getEngine().loadContent(html);
    }

    void print(PrinterJob job) { view.getEngine().print(job); }

    public enum Command {
        /** Cut command.*/
        CUT("cut"),
        /** Copy command.*/
        COPY("copy"),
        /** Paste command.*/
        PASTE("paste"),

        /** Undo command.*/
        UNDO("undo"),
        /** Redo command.*/
        REDO("redo"),

        /** Command to insert horizontal rule.*/
        INSERT_HORIZONTAL_RULE("inserthorizontalrule"),

        /** Align Left command.*/
        ALIGN_LEFT("justifyleft"),
        /** Align Center command.*/
        ALIGN_CENTER("justifycenter"),
        /** Align Right command.*/
        ALIGN_RIGHT("justifyright"),
        /** Align Justify command.*/
        ALIGN_JUSTIFY("justifyfull"),

        /** Insert bullets command.*/
        BULLETS("insertUnorderedList"),
        /** Insert numbers command.*/
        NUMBERS("insertOrderedList"),

        /** Indent command.*/
        INDENT("indent"),
        /** Outdent command.*/
        OUTDENT("outdent"),

        /** Format command.*/
        FORMAT("formatblock"),
        /** Font name command.*/
        FONT_FAMILY("fontname"),
        /** Font size command.*/
        FONT_SIZE("fontsize"),

        /** Bold command.*/
        BOLD("bold"),
        /** Italic command.*/
        ITALIC("italic"),
        /** Underline command.*/
        UNDERLINE("underline"),
        /** Strikethrough command.*/
        STRIKETHROUGH("strikethrough"),

        /** Foreground color command.*/
        FOREGROUND_COLOR("forecolor"),
        /** Background color command.*/
        BACKGROUND_COLOR("backcolor"),
        /** Style with CSS command.*/
        STYLEWITHCSS("styleWithCSS"),

        /** Insert newline command.*/
        INSERT_NEW_LINE("insertnewline"),
        /** Insert tab command.*/
        INSERT_TAB("inserttab");

        private final String command;

        Command(String command) {
            this.command = command;
        }

        /**
         * Gets the name of this command.
         *
         * @return the name of this command
         */
        public String getCommand() {
            return command;
        }
    }
}
