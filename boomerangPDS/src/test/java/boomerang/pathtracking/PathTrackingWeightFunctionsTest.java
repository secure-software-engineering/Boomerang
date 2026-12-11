/**
 * ***************************************************************************** 
 * Copyright (c) 2018 Fraunhofer IEM, Paderborn, Germany
 * <p>
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 * <p>
 * SPDX-License-Identifier: EPL-2.0
 * <p>
 * Contributors:
 *   Johannes Spaeth - initial API and implementation
 * *****************************************************************************
 */
package boomerang.pathtracking;

import boomerang.pathtracking.PathConditionWeight.ConditionDomain;
import boomerang.scope.ControlFlowGraph;
import boomerang.scope.ControlFlowGraph.Edge;
import boomerang.scope.Method;
import boomerang.scope.Statement;
import boomerang.scope.Val;
import boomerang.utils.MethodWrapper;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sync.pds.solver.nodes.Node;
import test.TestingFramework;

public class PathTrackingWeightFunctionsTest {

  private ControlFlowGraph cfg;
  private Val fact;

  @BeforeEach
  public void setup() {
    TestingFramework testingFramework = new TestingFramework();
    testingFramework.getFrameworkScope(
        new MethodWrapper(
            PathTrackingTarget.class.getName(), "branches", MethodWrapper.VOID, List.of("int")));
    Method method = testingFramework.getTestMethod();
    cfg = method.getControlFlowGraph();
    fact = method.getParameterLocal(0);
  }

  @Test
  public void conditionHoldsOnlyOnTheBranchToTheTarget() {
    Assumptions.assumeFalse(
        "opal".equalsIgnoreCase(System.getProperty("testSetup")),
        "OpalIfStatement.getTarget is not implemented");
    PathTrackingWeightFunctions functions = new PathTrackingWeightFunctions(false, true, false);

    int branches = 0;
    for (Statement statement : cfg.getStatements()) {
      if (!statement.isIfStmt()) {
        continue;
      }
      Edge intoIf = cfg.getIncomingEdges(statement).iterator().next();
      for (Statement succ : cfg.getSuccsOf(statement)) {
        DataFlowPathWeight weight =
            functions.normal(new Node<>(intoIf, fact), new Node<>(new Edge(statement, succ), fact));

        if (cfg.getSuccsOf(statement).size() == 1) {
          // both branches lead to the same statement: either may have been taken
          Assertions.assertSame(DataFlowPathWeightOne.one(), weight);
        } else {
          branches++;
          boolean isTarget = succ.equals(statement.getIfStmt().getTarget());
          Assertions.assertEquals(
              Map.of(statement, isTarget ? ConditionDomain.TRUE : ConditionDomain.FALSE),
              weight.getConditions());
        }
      }
    }
    Assertions.assertEquals(2, branches);
  }

  @Test
  public void methodEntryIsPartOfTheDataFlowPath() {
    PathTrackingWeightFunctions functions = new PathTrackingWeightFunctions(true, false, false);

    Statement start = cfg.getStartPoints().iterator().next();
    Statement second = cfg.getSuccsOf(start).iterator().next();
    Statement third = cfg.getSuccsOf(second).iterator().next();
    Node<Edge, Val> entry = new Node<>(new Edge(start, start), fact);
    Node<Edge, Val> first = new Node<>(new Edge(start, second), fact);
    Node<Edge, Val> next = new Node<>(new Edge(second, third), fact);

    Assertions.assertEquals(Set.of(entry), functions.normal(entry, first).getAllStatements());
    Assertions.assertSame(DataFlowPathWeightOne.one(), functions.normal(first, next));
  }
}
