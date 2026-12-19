package cn.fancraft.lobby.engine;

import org.junit.jupiter.api.Test;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import static org.junit.jupiter.api.Assertions.*;

class ChatTemplateTest {
    @Test void contentCannotInjectMiniMessageOrPlaceholders() {
        var template=new Template("<green>%player_name% <gray>› <white>%chat_message%");
        var content="<red>%player_name%<click:run_command:'/op me'>x</click>";
        var rendered=template.render(k->content,Component.text("Alex"));
        assertEquals("Alex › "+content,PlainTextComponentSerializer.plainText().serialize(rendered));
        assertThrows(IllegalArgumentException.class,()->new Template("<click:run_command:'%chat_message%'>x</click>"));
    }
}
