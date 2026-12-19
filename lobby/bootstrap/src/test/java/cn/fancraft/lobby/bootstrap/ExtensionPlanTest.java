package cn.fancraft.lobby.bootstrap;

import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExtensionPlanTest {
    private static ExtensionPlan spec(String id,String dep,String soft) {
        return new ExtensionPlan(id,Path.of(id+".jar"),"fixture."+id,
            dep==null?Set.of():Set.of(dep),soft==null?Set.of():Set.of(soft));
    }
    @Test void isolatesCyclesMissingAndTransitiveDependents() {
        var result=ExtensionPlan.order(Map.of("A",spec("A","B",null),"B",spec("B","A",null),
                "C",spec("C","B",null),"D",spec("D","Missing",null),"Valid",spec("Valid",null,"A")));
        assertEquals(List.of("Valid"),result.stream().map(ExtensionPlan::name).toList());
    }
    @Test void hardAndSoftDependenciesComeFirst() {
        var result=ExtensionPlan.order(Map.of("A",spec("A","Z",null),"B",spec("B",null,"A"),"Z",spec("Z",null,null)));
        assertEquals(List.of("Z","A","B"),result.stream().map(ExtensionPlan::name).toList());
    }
}
