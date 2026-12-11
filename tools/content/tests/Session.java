package io;

/** Standalone test transport; this file is outside Maven's production source roots. */
public class Session {
    public Message response;
    public void addmsg(Message message) { response = message; }
}
