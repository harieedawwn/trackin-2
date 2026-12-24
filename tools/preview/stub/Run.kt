fun main(){ val c=Class.forName("com.trackin.app.core.CoreTest"); var bad=0
 for(m in c.methods) if(m.annotations.any{it.annotationClass.simpleName=="Test"}) try{ m.invoke(c.getDeclaredConstructor().newInstance()); println("ok   ${m.name}") }catch(e:java.lang.reflect.InvocationTargetException){bad++; println("FAIL ${m.name}: ${e.targetException} @ ${e.targetException.stackTrace.filter{it.className.contains("trackin")}.take(2)}")}
 println("failed=$bad"); System.exit(if (bad>0) 1 else 0)}
