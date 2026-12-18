package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;
import emu.grasscutter.scripts.ScriptLoader;
import java.io.Reader;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.script.*;
import org.junit.jupiter.api.Test;

class ScriptLoadV56Test {
    private static final ScriptEngine ENGINE = new AbstractScriptEngine() {
        public Object eval(String script,ScriptContext context){return null;}
        public Object eval(Reader reader,ScriptContext context){return null;}
        public Bindings createBindings(){return new SimpleBindings();}
        public ScriptEngineFactory getFactory(){return null;}
    };
    @SuppressWarnings("unchecked") AtomicReference<Bindings> current() throws Exception {
        var field=ScriptLoader.class.getDeclaredField("currentBindings");field.setAccessible(true);
        return (AtomicReference<Bindings>)field.get(null);
    }
    interface Body {Object run(ScriptContext context)throws ScriptException;}
    CompiledScript script(Body body){
        return new CompiledScript(){
            public Object eval(ScriptContext context)throws ScriptException{return body.run(context);}
            public ScriptEngine getEngine(){return ENGINE;}
        };
    }
    @Test void nestedRequireAndFailuresRestoreTheOuterBindings() throws Exception {
        var ref=current();var original=ref.get();var outer=new SimpleBindings();var inner=new SimpleBindings();
        try {
            ScriptLoader.eval(script(context->{
                assertSame(outer,ref.get());
                ScriptLoader.eval(script(nested->{assertSame(inner,ref.get());return null;}),inner);
                assertSame(outer,ref.get());
                assertThrows(ScriptException.class,()->ScriptLoader.eval(script(nested->{throw new ScriptException("test");}),inner));
                assertSame(outer,ref.get());return null;
            }),outer);
            assertSame(original,ref.get());
        }finally{ref.set(original);}
    }
    @Test void simultaneousGroupLoadsCannotShareRequireBindings() throws Exception {
        var ref=current();var pool=Executors.newFixedThreadPool(2);
        try {
            var tasks=new java.util.ArrayList<Future<?>>();
            for(int i=0;i<10;i++) tasks.add(pool.submit(()->{
                var bindings=new SimpleBindings();
                try {ScriptLoader.eval(script(context->{
                    for(int k=0;k<500;k++){Thread.yield();assertSame(bindings,ref.get());}
                    return null;
                }),bindings);}catch(ScriptException error){throw new RuntimeException(error);}
            }));
            for(var task:tasks)task.get(10,TimeUnit.SECONDS);
        }finally{pool.shutdownNow();}
    }
}
