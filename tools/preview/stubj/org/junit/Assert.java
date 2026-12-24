package org.junit;
public class Assert {
  static void f(String m){throw new AssertionError(m);}
  public static void assertTrue(boolean b){if(!b)f("not true");}
  public static void assertTrue(String m,boolean b){if(!b)f(m);}
  public static void assertFalse(boolean b){if(b)f("not false");}
  public static void assertEquals(Object a,Object b){if(!a.equals(b))f("expected "+a+" got "+b);}
  public static void assertEquals(String m,Object a,Object b){if(!a.equals(b))f(m+" expected "+a+" got "+b);}
}
