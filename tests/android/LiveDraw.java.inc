    // Added only by build-lab.py. No saved pairing, business POST or external host.
    private volatile long labPause;
    private int labStep;
    private final String labTransport="LAB_TRANSPORT";
    private JSONObject labCall(String operation,JSONObject data)throws Exception {
        try(RemoteResponse r=HttpTransport.call(null,"http://127.0.0.1:LAB_PORT","/api/fixture/"+operation,
                data==null?null:PairingCode.utf8(data.toString()),3000,5000,"","","",null)) {
            if(r.status!=200)throw new java.io.IOException();return r.json(65536);
        }
    }
    private void startLab(){
        showWelcome(null);
        io.execute(()->{
            try {
                PairingCode offer=PairingCode.parse(labCall(labTransport,null).getString("code"));
                boolean p2p=labTransport.equals("p2p"),relay=labTransport.equals("relay");
                DeviceProfile profile;
                if(p2p){
                    WebRtcTransport rtc=new WebRtcTransport();
                    String answer=rtc.prepare(this,offer,null,nowMs()+11000);
                    labCall("answer",new JSONObject().put("code",answer));
                    profile=rtc.awaitPair(17000);ConnectionManager.handoff(profile,rtc);
                }else profile=HttpTransport.pair(offer,null,relay);
                ui.post(()->{
                    if(destroyed)return;
                    prefs.edit().putBoolean("relayAllowed",relay).putBoolean("stunAllowed",false)
                        .putString("mode",relay?"relay_only":p2p?"p2p_only":"lan_only").apply();
                    baseUrl=profile.primary();
                    connection=new ConnectionManager(this,prefs,profile,()->ui.post(this::routeChanged));
                    buildUi();
                    getWindow().getDecorView().getViewTreeObserver().addOnDrawListener(this::labDrawn);
                    loadState();
                });
            }catch(Throwable e){labFailed("setup "+e.getClass().getSimpleName());}
        });
    }
    private void labFailed(String reason){
        try{labCall("result",new JSONObject().put("ok",false).put("step",reason));}catch(Exception ignored){}
    }
    private void labDrawn(){
        if(labStep>19 || !online || !ready || !sseStarted || curThread==null || !currentThreadId.equals("alpha"))return;
        int k=labStep;
        JSONObject item=findItem(curThread,k==0?"seed":k<=9?"desktop-live":"mobile-live","");
        TextView target=item==null?null:assistantViews.get(itemKey(item));
        String expected=k==0?"准备测试":k<=9?"电脑进度 12345678".substring(0,5+Math.min(k,8)):"手机进度 123456789".substring(0,5+Math.min(k-9,9));
        // Persisted histories use app-server generated item IDs, so match the exact visible sample.
        if(target==null && k<=9)for(TextView v:assistantViews.values()){
            if(v.getText().toString().replace("▍","").equals(expected)){target=v;break;}
        }
        if(target==null || !target.isShown() || !target.getGlobalVisibleRect(new android.graphics.Rect()))return;
        String visible=target.getText().toString().replace("▍","");
        if(!visible.equals(expected) || k>=1 && k<=8 && (!isReadOnly() || !curThread.optBoolean("externalBusy")) || k==9 && isReadOnly() || k>=10 && k<=18 && !isBusy())return;
        if(k==19 && isBusy())return;
        labStep++;
        if(k==14)labPause=nowMs()+1450;
        final String via=connection.label();
        ui.post(()->io.execute(()->{
            try{labCall("draw",new JSONObject().put("index",k).put("via",via).put("window",assistantWindowSize()));}
            catch(Exception ignored){labFailed("ack "+k);}
        }));
    }
    private int assistantWindowSize(){ return visibleItems; }
