package com.babu.agentic.orchestration;
import java.util.List; import java.util.Locale; import org.springframework.stereotype.Component;
/**
 * Deterministic guardrails checked before any node executes. Judgment
 * (is the design good?) belongs to reviewers; these rules are not
 * negotiable by an agent: no destructive commands, no release actions
 * before the release gate, no writes outside the node's declared scope.
 */
@Component
public class PolicyEngine {
    private static final List<String> DESTRUCTIVE=List.of(
        "rm -rf","drop table","drop database","truncate table","force-push","force push",
        "git push --force","delete from","shutdown","mkfs");
    private static final List<String> RELEASE_ACTIONS=List.of(
        "deploy","publish","release to production","merge to main","tag release");
    public record Decision(boolean allowed,String reason){}
    public Decision check(Model.Run run,Model.NodeDef node,String action,String writePath){
        String a=action==null?"":action.toLowerCase(Locale.ROOT);
        for(String bad:DESTRUCTIVE) if(a.contains(bad))
            return new Decision(false,"Destructive action denied by policy: "+bad);
        boolean isRelease=RELEASE_ACTIONS.stream().anyMatch(a::contains);
        if(isRelease&&!run.gateApproved(Model.Gate.RELEASE)&&node.gate()!=Model.Gate.RELEASE)
            return new Decision(false,"Release action denied before RELEASE gate approval");
        if(writePath!=null&&node.writeScope().stream().noneMatch(writePath::startsWith))
            return new Decision(false,"Write outside node scope denied: "+writePath
                +" not under "+node.writeScope());
        return new Decision(true,"allowed");
    }
}
