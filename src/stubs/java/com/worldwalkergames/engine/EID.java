package com.worldwalkergames.engine;
public class EID {
    private final String s;
    public EID(String s) { this.s = s; }
    @Override public String toString() { return s; }
    @Override public boolean equals(Object o) { return o instanceof EID && ((EID) o).s.equals(s); }
    @Override public int hashCode() { return s.hashCode(); }
}
