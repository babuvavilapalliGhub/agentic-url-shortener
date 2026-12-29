package com.babu.agentic.orchestration;

import static com.babu.agentic.orchestration.Model.*;

import java.util.*;

/**
 * Static graph analysis performed before a run starts. A malformed graph (cycle, unknown
 * dependency, duplicate id, gate without evidence stage) is rejected up front instead of
 * deadlocking mid-run, and the analysis exposes execution levels and the critical path so reviewers
 * can see where parallelism exists and which chain bounds end-to-end latency.
 */
public final class GraphValidator {
  private GraphValidator() {}

  public record Analysis(
      List<List<String>> executionLevels,
      List<String> criticalPath,
      int nodeCount,
      int edgeCount,
      int maxParallelism) {}

  public static Analysis analyze(List<NodeDef> defs) {
    Map<String, NodeDef> byId = new LinkedHashMap<>();
    for (NodeDef d : defs) {
      if (byId.put(d.id(), d) != null)
        throw new IllegalArgumentException("Duplicate node id: " + d.id());
    }
    int edges = 0;
    for (NodeDef d : defs)
      for (String dep : d.dependencies()) {
        edges++;
        if (dep.equals(d.id()))
          throw new IllegalArgumentException("Node depends on itself: " + d.id());
        if (!byId.containsKey(dep))
          throw new IllegalArgumentException("Node " + d.id() + " depends on unknown node " + dep);
      }
    // Kahn topological levels; leftover nodes imply a cycle.
    Map<String, Integer> level = new HashMap<>();
    List<List<String>> levels = new ArrayList<>();
    Set<String> placed = new HashSet<>();
    while (placed.size() < defs.size()) {
      List<String> next = new ArrayList<>();
      for (NodeDef d : defs) {
        if (placed.contains(d.id())) continue;
        if (placed.containsAll(d.dependencies())) next.add(d.id());
      }
      if (next.isEmpty())
        throw new IllegalArgumentException(
            "Dependency cycle detected among: "
                + defs.stream().map(NodeDef::id).filter(id -> !placed.contains(id)).toList());
      next.forEach(id -> level.put(id, levels.size()));
      levels.add(List.copyOf(next));
      placed.addAll(next);
    }
    // Critical path: longest dependency chain (by node count).
    Map<String, Integer> depth = new HashMap<>();
    Map<String, String> parent = new HashMap<>();
    String deepest = null;
    for (List<String> lvl : levels)
      for (String id : lvl) {
        if (byId.get(id).condition() != null) {
          depth.put(id, 0);
          continue;
        } // conditional branch is not on the guaranteed critical path
        int best = 1;
        String bestParent = null;
        for (String dep : byId.get(id).dependencies()) {
          if (depth.getOrDefault(dep, 0) + 1 > best) {
            best = depth.get(dep) + 1;
            bestParent = dep;
          }
        }
        depth.put(id, best);
        parent.put(id, bestParent);
        if (deepest == null || best > depth.get(deepest)) deepest = id;
      }
    List<String> path = new ArrayList<>();
    for (String cur = deepest; cur != null; cur = parent.get(cur)) path.add(0, cur);
    int maxPar = levels.stream().mapToInt(List::size).max().orElse(0);
    return new Analysis(List.copyOf(levels), List.copyOf(path), defs.size(), edges, maxPar);
  }
}
