package app.reardeck.server;
oneway interface IRearListener {
    void onTasksChanged();
    /** A touch that began at a watched edge, or edge -1 and no position for one anywhere else. */
    /** What ChatGPT is doing, while its rear screen is open. See ChatBridge.report. */
    void onChat(in Bundle state);
    void onTouch(int edge, int action, float x, float y, long time);
}
