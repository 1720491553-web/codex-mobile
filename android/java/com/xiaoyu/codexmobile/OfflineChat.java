package com.xiaoyu.codexmobile;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.LinkedHashMap;
import java.util.Map;

/** Memory only. Kept separate from device profiles, message transport and task recovery. */
final class OfflineChat {
    private final Map<String,JSONObject> conversations = new LinkedHashMap<>();
    private final JSONObject state = new JSONObject();
    private int counter;
    static final String NOTES = "**本周工作记录**\n\n完成移动端原型，整理了界面规范。\n\n下周安排\n\n"
            + "1. 检查小屏幕上的中文排版。\n2. 完成横屏测试，记录首帧和滑动耗时。\n3. 整理反馈，更新发布说明。";

    OfflineChat(String[] levels) throws JSONException {
        JSONArray models = new JSONArray();
        for (String channel : new String[]{"A", "B"}) {
            models.put(new JSONObject().put("id","gpt-6.3-astra__via__"+channel)
                    .put("displayName","GPT 6.3 Astra · 模拟渠道 "+channel)
                    .put("efforts",new JSONArray(java.util.Arrays.asList(levels))));
        }
        models.put(new JSONObject().put("id","offline-mini").put("displayName","轻量模型 · 本地示例")
                .put("efforts",new JSONArray(java.util.Arrays.asList("low","medium","high"))));
        state.put("models",models).put("model",models.getJSONObject(0).getString("id"))
                .put("effort","high").put("cwd","D:/示例/移动客户端").put("currentThreadId","");
        String[] titles={"整理本周的开发进度","设计一个计时器组件","分析首屏加载速度","整理项目文件","生成发布说明","讨论深色模式","旧版设计草稿"};
        for(int i=0;i<titles.length;i++){
            JSONObject thread = create(titles[i]);
            thread.put("archived",i==titles.length-1);
            if(i%2==1) thread.put("cwd","D:/示例/设计笔记");
            add(thread,"user",titles[i]+"。");
            add(thread,"assistant",i==0 ? NOTES : "这是一段离线对话示例。当前主题是 **"+titles[i]+"**。");
            if (i==0) {
                add(thread,"user","给我一段测量耗时的代码。");
                add(thread,"assistant","用 `System.nanoTime()` 记录经过时间，避免系统时钟调整影响结果。\n\n"
                        +"```java\nlong start = System.nanoTime();\nrender();\nlong elapsed = System.nanoTime() - start;\n```\n\n"
                        +"**分析结果**\n\n将耗时除以 `1_000_000.0` 即可得到毫秒数。多采几轮，重点关注最慢的几帧。");
            }
        }
    }

    private JSONObject create(String title) throws JSONException {
        String id = "offline-"+(++counter);
        JSONObject thread = new JSONObject().put("id",id).put("title",title)
                .put("model",state.get("model")).put("effort",state.get("effort")).put("cwd",state.get("cwd"))
                .put("items",new JSONArray());
        conversations.put(id,thread);
        return thread;
    }

    JSONObject add(JSONObject thread,String kind,String text) throws JSONException {
        JSONObject item = new JSONObject().put("id","item-"+(++counter)).put("kind",kind)
                .put("turnId",thread.optString("turnId","")).put("text",text);
        thread.getJSONArray("items").put(item);
        return item;
    }

    private JSONObject snapshot() throws JSONException {
        JSONArray rows = new JSONArray(), archived = new JSONArray();
        for (JSONObject thread:conversations.values()) {
            (thread.optBoolean("archived") ? archived : rows).put(thread);
        }
        state.put("threads",rows).put("archived",archived);
        return new JSONObject().put("state",state).put("ready",true).put("threads",rows)
                .put("archived",archived).put("thread",conversations.get(state.optString("currentThreadId")));
    }

    JSONObject respond(String path, JSONObject body) throws JSONException {
        String id = body == null ? "" : body.optString("threadId");
        JSONObject thread = conversations.get(id);
        switch (path.split("\\?",2)[0]) {
            case "/api/threads": case "/api/state": return snapshot();
            case "/api/new": state.put("currentThreadId","");return snapshot();
            case "/api/switch":
                if (thread==null) throw new JSONException("找不到示例会话");
                state.put("currentThreadId",id).put("model",thread.get("model")).put("effort",thread.get("effort"));
                return snapshot();
            case "/api/rename":
                if (thread!=null) thread.put("title",body.get("title"));
                return snapshot();
            case "/api/archive":
                if (thread!=null) thread.put("archived",body.getBoolean("archived"));
                if (body.getBoolean("archived") && id.equals(state.optString("currentThreadId"))) state.put("currentThreadId","");
                return snapshot();
            case "/api/settings":
                for(String key:new String[]{"model","effort","userName","appName","cwd"}) {
                    if(!body.has(key))continue;
                    state.put(key,body.get(key));
                    if(thread!=null && ("effort".equals(key)||"model".equals(key)))thread.put(key,body.get(key));
                }
                return body;
            case "/api/send":
                String text = body.getString("text");
                if (thread==null) {
                    thread=create(text.substring(0,text.offsetByCodePoints(0,Math.min(24,text.codePointCount(0,text.length())))));
                    state.put("currentThreadId",thread.get("id"));
                }
                thread.put("busy",true).put("turnId","turn-"+(++counter));
                add(thread,"user",text);
                return snapshot().put("threadId",thread.get("id"));
            case "/api/library":
                return new JSONObject().put("items",new JSONArray().put(new JSONObject().put("key","notes")
                        .put("name","本周工作记录.md").put("source","artifact").put("size",NOTES.getBytes(java.nio.charset.StandardCharsets.UTF_8).length)));
            default: throw new JSONException("此操作需要连接电脑");
        }
    }
}
