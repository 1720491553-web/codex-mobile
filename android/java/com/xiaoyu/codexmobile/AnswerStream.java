package com.xiaoyu.codexmobile;

/** Consume only new text, holding partial Markdown delimiters until the next delta. */
final class AnswerStream {
    enum Style { TEXT, BOLD, INLINE, LANGUAGE, CODE }
    interface Sink {
        void clear();
        void append(String text, int start, int end, Style style);
    }

    private String previous = "";
    private int cursor;
    private Style style = Style.TEXT;
    private boolean bold;

    void update(String text, Sink sink) {
        if (!text.startsWith(previous)) {
            sink.clear();
            cursor = 0;
            style = Style.TEXT;
            bold = false;
        }
        previous = text;
        int i = cursor, start = i, n = text.length();
        while (i < n) {
            char ch = text.charAt(i);
            if (ch == '\r' || Character.isHighSurrogate(ch) && i+1==n) {
                emit(sink,text,start,i);
                if (i+1==n) { cursor=i; return; }
                if (text.charAt(i+1)!='\n') emit(sink,text,i,i+1);
                start=++i;
                continue;
            }
            if (style == Style.LANGUAGE) {
                if (ch=='\n') { style=Style.CODE; start=i+1; }
                ++i;
                continue;
            }
            if (ch=='`') {
                emit(sink,text,start,i);
                start=i;
                if (style==Style.INLINE) {
                    style=bold ? Style.BOLD : Style.TEXT;
                    start=++i;
                    continue;
                }
                int count=1;
                while (count<3 && i+count<n && text.charAt(i+count)=='`') ++count;
                if (count<3 && i+count==n) break;
                if (count==3) {
                    style=style==Style.CODE ? Style.TEXT : Style.LANGUAGE;
                    bold=false;
                    i+=3;
                } else if (style==Style.CODE) {
                    emit(sink,text,i,i+count);
                    i+=count;
                } else {
                    style=Style.INLINE;
                    ++i;
                }
                start=i;
                continue;
            }
            if (ch=='*' && (style==Style.TEXT || style==Style.BOLD)) {
                if (i+1==n) break;
                if (text.charAt(i+1)=='*') {
                    emit(sink,text,start,i);
                    bold=!bold;
                    style=bold ? Style.BOLD : Style.TEXT;
                    i+=2;
                    start=i;
                    continue;
                }
            }
            ++i;
        }
        emit(sink,text,start,i);
        cursor=i;
    }

    private void emit(Sink sink, String text, int start, int end) {
        if (end>start && style!=Style.LANGUAGE) sink.append(text,start,end,style);
    }
}
