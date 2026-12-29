package dev.eloadoa.quests;
import org.bukkit.event.Event;
import org.bukkit.plugin.Plugin;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.UUID;

/** Read-only existing Foreman v2 counter. */
final class ForemanHook {
    private final Method getter;
    ForemanHook(Plugin skript)throws ReflectiveOperationException {
        Class<?> vars=Class.forName("ch.njol.skript.variables.Variables",true,skript.getClass().getClassLoader());
        getter=vars.getMethod("getVariable",String.class,Event.class,boolean.class);
    }
    boolean active()throws ReflectiveOperationException{
        Object value=getter.invoke(null,"eloadoa::foreman-v2::phase::built",null,false);
        if(!(value instanceof Number n))return false;
        int phase=new BigDecimal(n.toString()).intValueExact();
        return phase>=1&&phase<=5;
    }
    long total(UUID player)throws ReflectiveOperationException{
        Object value=getter.invoke(null,"eloadoa::foreman-v2::players::"+player+"::total",null,false);
        if(value==null)return 0;
        if(!(value instanceof Number n))throw new IllegalArgumentException("Invalid Foreman total");
        long result=new BigDecimal(n.toString()).longValueExact();
        if(result<0)throw new IllegalArgumentException("Negative Foreman total");return result;
    }
}
