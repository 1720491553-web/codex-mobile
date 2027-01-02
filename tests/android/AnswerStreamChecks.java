package com.xiaoyu.codexmobile;

public final class AnswerStreamChecks implements AnswerStream.Sink {
    private final StringBuilder result = new StringBuilder();
    private final StringBuilder formats = new StringBuilder();
    private int resets;
    private static int checks;

    @Override public void clear() {
        result.setLength(0);
        formats.setLength(0);
        resets++;
    }
    @Override public void append(String text,int start,int end,AnswerStream.Style style) {
        result.append(text,start,end);
        for (int i=start;i<end;++i) formats.append(style.name().charAt(0));
    }
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Streaming check "+(checks+1));
        ++checks;
    }
    public static void main(String[] args) {
        String input="正文**标题** `hello`\r\n```js\nx ** y\n```\n结束\ud83c\udf1f";
        String expected="正文标题 hello\nx ** y\n\n结束\ud83c\udf1f";
        for (int step : new int[]{1,2,3,7,input.length()}) {
            AnswerStream stream=new AnswerStream();
            AnswerStreamChecks sink=new AnswerStreamChecks();
            for (int i=0;i<input.length();i+=step) {
                stream.update(input.substring(0,Math.min(input.length(),i+step)),sink);
                check(expected.startsWith(sink.result.toString()));
            }
            stream.update(input,sink);
            check(expected.contentEquals(sink.result));
            check(sink.formats.toString().equals("TTBBTIIIIITCCCCCCCTTTTT"));
            check(sink.resets==0);
            stream.update("**修订",sink);
            check(sink.resets==1 && sink.result.toString().equals("修订") && sink.formats.toString().equals("BB"));
            stream.update("**修订** 2 * 3",sink);
            check(sink.result.toString().equals("修订 2 * 3"));
            stream.update("",sink);
            check(sink.result.length()==0 && sink.resets==2);
        }
        System.out.println("Streaming text checks passed: "+checks);
    }
}
