    // Test-only source, spliced into the activity copy under android/build by build-preview.py.
    private JSONObject fixture;
    private int testWidth() {
        int dpWidth = getIntent().getIntExtra("widthDp", 0);
        return dpWidth > 0 ? dp(dpWidth) : getResources().getDisplayMetrics().widthPixels;
    }
    private void offlineScreen() {
        try {
            String demo = getIntent().getStringExtra("screen");
            boolean sample = "sample".equals(demo) || "unassigned".equals(demo), archived = "readonly".equals(demo), stream = "stream".equals(demo);
            String theme = getIntent().getStringExtra("theme");
            if (theme != null) themeMode = theme;
            JSONObject state = new JSONObject();
            String id = sample || archived || stream ? "mock" : "";
            state.put("currentThreadId", id).put("appName", "Codex 远程").put("userName", "我").put("model", "local-a").put("effort", "persistent").put("cwd", "D:/Demo/移动客户端");
            JSONArray models = new JSONArray();
            models.put(new JSONObject().put("id", "local-a").put("displayName", "GPT-6.3-Astra").put("efforts",new JSONArray(java.util.Arrays.asList(EFFORT_KEYS))));
            models.put(new JSONObject().put("id", "local-b").put("displayName", "轻量模型").put("efforts",new JSONArray(java.util.Arrays.asList("low", "medium", "high"))).put("defaultEffort", "medium"));
            state.put("models", models);
            JSONArray rows = new JSONArray();
            String[] titles = {"整理本周的设计笔记", "旅行相册排版", "分析应用启动速度", "开发一个 Android 小组件", "梳理项目目录结构", "首页图标与深色模式", "导出本月图表", "准备发布说明", "检查文件预览", "整理快捷操作", "一个稍长一些的标题用于检查小屏幕窄栏中的文本省略效果"};
            for (int i=0; i<titles.length; ++i) rows.put(new JSONObject().put("id", "demo-"+i).put("title",titles[i]).put("effort", i%2==0?"medium":"high").put("cwd", i%3==0 ? "D:/Demo/移动客户端" : "D:/Demo/设计笔记"));
            state.put("threads", rows);
            JSONArray history = new JSONArray().put(new JSONObject().put("title","春季项目回顾").put("id", "sample-archive").put("cwd", "D:/Demo/设计笔记").put("archived", true));
            state.put("archived",history);
            fixture = new JSONObject().put("state",state).put("threads",rows).put("archived",history);
            if (!id.isEmpty()) {
                JSONArray items = new JSONArray();
                items.put(new JSONObject().put("kind", "user").put("text", "帮我整理一下今天的开发进度。").put("id", "q1"));
                items.put(new JSONObject().put("kind", "command").put("command", "查看界面测试结果").put("output", "已整理样例布局").put("id", "progress"));
                items.put(new JSONObject().put("kind", "assistant").put("id", "a1").put("text", "**今天完成了三项界面调整**\n\n• 在侧栏增加了搜索，可以按标题或项目查找。\n• 把常用工具放进底栏，长按就能固定。\n• 调整了深色模式下的按钮和文字对比度。"));
                items.put(new JSONObject().put("kind", "user").put("text", "文件也整理好了吗？").put("id", "q2"));
                items.put(new JSONObject().put("kind", "assistant").put("id", "a2").put("text", stream ? "" : "整理好了。点下方的文件名可以预览内容，也可以点右侧的下载按钮保存到手机。"));
                for(int i=0;i<items.length();i++)items.getJSONObject(i).put("turnId",i<3?"t1":"t2");
                if(stream)items.getJSONObject(4).put("id","a1"); // reused ID, different turn
                curThread = new JSONObject().put("turnId","t2").put("id", id).put("title", "界面调整").put("items", items).put("busy",stream).put("archived", archived).put("readOnly", archived);
                JSONObject outputs=new JSONObject().put("t1",new JSONArray().put(new JSONObject().put("name","开发进度.md").put("size",1852).put("change","new").put("assistantMessageId","a1")));
                if (!stream)outputs.put("t2",new JSONArray().put(new JSONObject().put("name","界面清单.txt").put("size",736).put("change","new")));
                if ("unassigned".equals(demo))outputs.put("unmapped",new JSONArray().put(new JSONObject().put("name","旧版说明.txt").put("size",512)));
                curThread.put("filesByTurn",outputs);
            }
            JSONArray plugins = new JSONArray(), skills = new JSONArray(), mcp = new JSONArray();
            plugins.put(new JSONObject().put("displayName","Documents").put("name","documents").put("enabled", true).put("developerName","OpenAI").put("shortDescription", "创建、阅读和编辑文档"));
            plugins.put(new JSONObject().put("displayName","PDF").put("name","pdf").put("enabled", true).put("shortDescription", "查看和整理 PDF 文件"));
            plugins.put(new JSONObject().put("displayName","Spreadsheets").put("name","spreadsheets").put("enabled", true).put("shortDescription", "整理电子表格并分析数据"));
            plugins.put(new JSONObject().put("displayName","Presentations").put("name","presentations").put("enabled",true).put("shortDescription", "制作与修改演示文稿"));
            plugins.put(new JSONObject().put("displayName","Browser").put("name","browser").put("enabled",false).put("shortDescription", "在浏览器中查看网页"));
            skills.put(new JSONObject().put("name", "codex-mobile").put("shortDescription", "管理手机端配对与连接"));
            skills.put(new JSONObject().put("name", "imagegen").put("displayName","Image Gen").put("description","生成或编辑图片"));
            mcp.put(new JSONObject().put("name", "notes").put("pluginId", JSONObject.NULL).put("tools",new JSONArray().put(new JSONObject().put("name","list_notes").put("description", "列出笔记标题"))));
            fixture.put("plugins", plugins).put("skills", skills).put("mcp", mcp);
            JSONArray files = new JSONArray();
            int i=0;
            for (String name : new String[]{"开发进度.md", "封面.png", "设计笔记.txt", "README.md", "界面规范.pdf", "示例数据.csv", "客户端演示.apk", "测试结果.json", "工作区文档与说明.docx"}) {
                files.put(new JSONObject().put("name", name).put("rel", "示例/" + name).put("size", 1843*(i+1)).put("source", (i%3==0)?"artifact":"workspace").put("key","demo"+i++));
            }
            fixture.put("items", files);
            applyState(state);
            online = ready = true;
            baseUrl = "https://demo.invalid";
            buildUi();
            int height = getIntent().getIntExtra("heightDp", 0);
            if (height > 0) getWindow().setLayout(testWidth(), dp(height));
            if ("draft".equals(demo)) {
                input.setText("帮我整理这些文件中的要点"); draft().files.add("草案.pdf");draft().files.add("封面.png");renderAttachments();
            }
            if ("connection".equals(demo) || "disconnected".equals(demo)) {
                prefs.edit().remove("mode").remove("relayAllowed").remove("stunAllowed").remove("autoReconnect").remove("advancedNetwork").remove("p2pTimeout").apply();
                if ("disconnected".equals(demo)) disconnected(ConnectionManager.HELP + " 中继未启用。");
                ui.post(() -> openConnectionSheet());
            }
            if ("welcome".equals(demo)) showWelcome(null);
            if ("sheet".equals(demo)) ui.post(() -> openSettingsSheet());
            if (stream) {
                for (int n = 0; n < 40; n++) {
                    final int k = n;
                    ui.postDelayed(() -> {
                        try {
                            JSONObject event=new JSONObject().put("threadId","mock").put("turnId","t2");
                            handleSse("delta", new JSONObject(event.toString()).put("itemId", "a1").put("field", "text").put("delta", k % 10 == 0 ? "示例 " : ".").toString());
                            JSONArray eventFiles=new JSONArray().put(new JSONObject().put("name","界面清单.txt").put("turnId","t2").put("assistantMessageId","a1").put("size",736));
                            if (k==2) handleSse("livefiles",event.put("files",eventFiles).toString());
                            if (k==39) {
                                handleSse("turn",event.put("busy",false).toString());
                                handleSse("files",event.put("files",eventFiles).toString());
                            }
                        } catch (Exception e) {throw new RuntimeException(e);}
                    }, 3000 + n*80);
                }
            }
        } catch (Exception e) { throw new RuntimeException(e); }
    }
    private void apiGet(String path, JsonCb cb) { ui.post(() -> cb.onOk(fixture)); }
    private void apiPost(String path, JSONObject body, JsonCb cb) { throw new AssertionError("Offline preview forbids POST"); }
    private void request(String method, String path, Object body, JsonCb cb) { throw new AssertionError("Offline preview forbids requests"); }
    private void startSse() { throw new AssertionError("Offline preview forbids network"); }
    private InputStream openPreviewStream(String url) throws java.io.IOException {
        if (url.contains("demo1&") || url.contains("idx=1&") || url.contains("/api/media?"))
            return getResources().openRawResource(R.mipmap.ic_launcher);
        String text = "**本周进度**" + (char)10 + (char)10 + "首页布局已调整，资料库支持按文件类型筛选。" + (char)10 + (char)10 + "下一步是检查小屏幕的显示效果。";
        return new java.io.ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
    private void downloadToDevice(String url, String name) { throw new AssertionError("Offline preview forbids downloads"); }
