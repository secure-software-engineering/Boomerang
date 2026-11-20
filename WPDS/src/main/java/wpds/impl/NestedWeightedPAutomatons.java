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
import wpds.interfaces.State;

public interface NestedWeightedPAutomatons<N extends Location, D extends State, W extends Weight> {

  void putSummaryAutomaton(D target, WeightedPAutomaton<N, D, W> aut);

  WeightedPAutomaton<N, D, W> getSummaryAutomaton(D target);

  /**
   * The automaton that holds a transition of {@code root}. With summaries, a transition belongs to
   * the summary of its target state. A generated state gets its summary on first use; any other
   * state without a summary belongs to {@code root}. The home of a transition must not change, or
   * its weight is looked up where it was never stored, so every insertion goes through here.
   */
  default WeightedPAutomaton<N, D, W> automatonFor(
      WeightedPAutomaton<N, D, W> root, Transition<N, D> trans) {
    if (!root.nested()) {
      return root;
    }
    D target = trans.getTarget();
    if (root.isGeneratedState(target)) {
      return summaryOf(target, root, root);
    }
    WeightedPAutomaton<N, D, W> summary = getSummaryAutomaton(target);
    return summary != null ? summary : root;
  }

  /**
   * The summary of a generated state of {@code root}, created on first use. A summary that already
   * exists, possibly created by another query, is nested into {@code context}, so that listeners on
   * it see the summary's transitions.
   */
  default WeightedPAutomaton<N, D, W> summaryOf(
      D state, WeightedPAutomaton<N, D, W> root, WeightedPAutomaton<N, D, W> context) {
    WeightedPAutomaton<N, D, W> summary = getSummaryAutomaton(state);
    if (summary == null) {
      summary = context.createNestedAutomaton(state);
      putSummaryAutomaton(state, summary);
      summary.setInitialAutomaton(root);
    } else if (summary != context && summary != root) {
      context.addNestedAutomaton(summary);
    }
    return summary;
  }
}
