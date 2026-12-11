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
package wpds.impl;

import de.fraunhofer.iem.Location;
import de.fraunhofer.iem.wildcard.Wildcard;
import java.util.ArrayList;
import java.util.LinkedList;
import wpds.interfaces.IPushdownSystem;
import wpds.interfaces.State;

/**
 * Weighted pre* saturation (Schwoon, "Model-Checking Pushdown Systems", 2002; Reps et al.,
 * "Weighted pushdown systems and their application to interprocedural dataflow analysis", 2005).
 * Adds transitions to the initial automaton until it accepts all configurations that can reach a
 * configuration accepted by the initial automaton. The weight of a transition combines the weights
 * of all rule sequences that derive it.
 */
public class PreStar<N extends Location, D extends State, W extends Weight> {
  private final LinkedList<Transition<N, D>> worklist = new LinkedList<>();
  private IPushdownSystem<N, D, W> pds;
  private WeightedPAutomaton<N, D, W> fa;

  public WeightedPAutomaton<N, D, W> prestar(
      IPushdownSystem<N, D, W> pds, WeightedPAutomaton<N, D, W> initialAutomaton) {
    this.pds = pds;
    this.fa = initialAutomaton;
    worklist.clear();
    worklist.addAll(fa.getTransitions());

    // <p, l> -> <p', eps> adds (p, l, p')
    for (PopRule<N, D, W> r : pds.getPopRules()) {
      update(new Transition<>(r.getS1(), r.getL1(), r.getS2()), r.getWeight());
    }

    while (!worklist.isEmpty()) {
      Transition<N, D> t = worklist.removeFirst();
      W weight = fa.getWeightFor(t);

      // <p1, l1> -> <p, l> and (p, l, q) add (p1, l1, q)
      for (NormalRule<N, D, W> r : pds.getNormalRulesEnding(t.getStart(), t.getLabel())) {
        update(
            new Transition<>(r.getS1(), r.getL1(), t.getTarget()), extend(r.getWeight(), weight));
      }

      // <p1, l1> -> <p, l l2>, (p, l, q) and (q, l2, q') add (p1, l1, q'); t is (p, l, q)
      for (PushRule<N, D, W> r : pds.getPushRulesEnding(t.getStart(), t.getLabel())) {
        for (Transition<N, D> callSiteTrans : new ArrayList<>(fa.getTransitions())) {
          if (!callSiteTrans.getStart().equals(t.getTarget())
              || !matchesCallSite(r, callSiteTrans.getLabel())) {
            continue;
          }
          update(
              new Transition<>(
                  r.getS1(), labelOf(r, callSiteTrans.getLabel()), callSiteTrans.getTarget()),
              extend(extend(r.getWeight(), weight), fa.getWeightFor(callSiteTrans)));
        }
      }

      // Same rule shape, but t is (q, l2, q')
      for (PushRule<N, D, W> r : pds.getPushRules()) {
        if (!matchesCallSite(r, t.getLabel())) {
          continue;
        }
        W topWeight = fa.getWeightFor(new Transition<>(r.getS2(), r.getL2(), t.getStart()));
        if (topWeight == null) {
          continue;
        }
        update(
            new Transition<>(r.getS1(), labelOf(r, t.getLabel()), t.getTarget()),
            extend(extend(r.getWeight(), topWeight), weight));
      }
    }

    return fa;
  }

  private boolean matchesCallSite(PushRule<N, D, W> r, N label) {
    return r.getCallSite() instanceof Wildcard || r.getCallSite().equals(label);
  }

  private N labelOf(PushRule<N, D, W> r, N callSiteLabel) {
    return r.getCallSite() instanceof Wildcard ? callSiteLabel : r.getL1();
  }

  @SuppressWarnings("unchecked")
  private W extend(W first, W second) {
    return (W) first.extendWith(second);
  }

  private void update(Transition<N, D> trans, W weight) {
    if (trans.getLabel() instanceof Wildcard) {
      throw new RuntimeException("INVALID TRANSITION");
    }
    if (fa.addWeightForTransition(trans, weight)) {
      worklist.add(trans);
    }
  }
}
