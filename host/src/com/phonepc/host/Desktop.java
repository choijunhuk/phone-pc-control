package com.phonepc.host;

import java.util.List;

interface Desktop {
    record Display(int id, String name, int width, int height) {}
    List<Display> displays();
    byte[] frame(int display, int width) throws Exception;
    void input(String type, java.util.Map<String, String> values) throws Exception;
    void release();
    void launch(String id) throws Exception;
    List<Action> actions();
    record Action(String id, String name, String kind) {}
}
