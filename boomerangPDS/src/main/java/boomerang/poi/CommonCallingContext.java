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
package boomerang.poi;

import boomerang.scope.ControlFlowGraph.Edge;
import boomerang.scope.Val;
import boomerang.solver.AbstractBoomerangSolver;
import java.util.LinkedHashSet;
import java.util.Set;
import sync.pds.solver.nodes.GeneratedState;
import sync.pds.solver.nodes.INode;
import wpds.impl.Transition;
import wpds.impl.Weight;
import wpds.impl.WeightedPAutomaton;
import wpds.interfaces.WPAStateListener;

/**
 * Runs an action once two forward solvers reach a statement in a common calling context.
 *
 * <p>Two values only meet at a statement within the same activation of its method, i.e. when
 * both were passed in by the same call site. A solver whose propagation started in the method,
 * or left it unbalanced, has no calling context there and matches every context of the other
 * solver.
 */
public class CommonCallingContext<W extends Weight> {

  private final Edge stmt;
  private final Runnable action;
  private final Side base;
  private final Side flow;
  private boolean done;

  public CommonCallingContext(
      AbstractBoomerangSolver<W> baseSolver,
      Val baseVar,
      AbstractBoomerangSolver<W> flowSolver,
      Val flowVar,
      Edge stmt,
      Runnable action) {
    this.stmt = stmt;
    this.action = action;
    this.base = new Side(baseSolver, baseVar);
    this.flow = new Side(flowSolver, flowVar);
    base.other = flow;
    flow.other = base;
  }

  public void start() {
    base.start();
    flow.start();
  }

  private void fire() {
    if (!done) {
      done = true;
      action.run();
    }
  }

  private final class Side {
    private final AbstractBoomerangSolver<W> solver;
    private final Val fact;
    private final Set<Edge> callSites = new LinkedHashSet<>();
    private Side other;

    private Side(AbstractBoomerangSolver<W> solver, Val fact) {
      this.solver = solver;
      this.fact = fact;
    }

    private void start() {
      WeightedPAutomaton<Edge, INode<Val>, W> callAutomaton = solver.getCallAutomaton();
      callAutomaton.registerListener(
          (Transition<Edge, INode<Val>> t, W w, WeightedPAutomaton<Edge, INode<Val>, W> aut) -> {
            if (done
                || t.getStart() instanceof GeneratedState
                || !t.getLabel().equals(stmt)
                || !t.getStart().fact().equals(fact)) {
              return;
            }
            INode<Val> context = t.getTarget();
            if (aut.isUnbalancedState(context) || callAutomaton.isUnbalancedState(context)) {
              fire();
              return;
            }
            callAutomaton.registerListener(new CallSiteListener(context, this));
          });
    }

    private void addCallSite(Edge callSite) {
      if (done) {
        return;
      }
      if (callSite.equals(solver.getCallAutomaton().epsilon())) {
        fire();
        return;
      }
      if (callSites.add(callSite) && other.callSites.contains(callSite)) {
        fire();
      }
    }
  }

  private final class CallSiteListener extends WPAStateListener<Edge, INode<Val>, W> {
    private final Side side;

    private CallSiteListener(INode<Val> state, Side side) {
      super(state);
      this.side = side;
    }

    @Override
    public void onOutTransitionAdded(
        Transition<Edge, INode<Val>> t, W w, WeightedPAutomaton<Edge, INode<Val>, W> aut) {
      side.addCallSite(t.getLabel());
    }

    @Override
    public void onInTransitionAdded(
        Transition<Edge, INode<Val>> t, W w, WeightedPAutomaton<Edge, INode<Val>, W> aut) {}

    @Override
    public int hashCode() {
      return 31 * super.hashCode() + System.identityHashCode(side);
    }

    @Override
    public boolean equals(Object obj) {
      return super.equals(obj) && ((CallSiteListener) obj).side == side;
    }
  }
}
