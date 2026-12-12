package io;

import java.util.ArrayList;
import java.util.List;

/** Captures real production packets without opening sockets or game accounts. */
public class Session {
    public final List<Message> messages = new ArrayList<>();
    public void addmsg(Message message) { messages.add(message); }
}
