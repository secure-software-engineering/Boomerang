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

import de.fraunhofer.iem.Empty;
import de.fraunhofer.iem.Location;
import de.fraunhofer.iem.wildcard.ExclusionWildcard;
import de.fraunhofer.iem.wildcard.Wildcard;
import wpds.interfaces.IPushdownSystem;
import wpds.interfaces.State;
import wpds.interfaces.WPAStateListener;
import wpds.interfaces.WPAUpdateListener;
import wpds.interfaces.WPDSUpdateListener;

public abstract class PostStar<N extends Location, D extends State, W extends Weight> {
  private IPushdownSystem<N, D, W> pds;
  private WeightedPAutomaton<N, D, W> fa;

  public void poststar(IPushdownSystem<N, D, W> pds, WeightedPAutomaton<N, D, W> initialAutomaton) {
    this.pds = pds;
    this.fa = initialAutomaton;
    fa.setInitialAutomaton(fa);
    this.pds.registerUpdateListener(new PostStarUpdateListener(fa));
  }

  private class PostStarUpdateListener implements WPDSUpdateListener<N, D, W> {

    private final WeightedPAutomaton<N, D, W> aut;

    public PostStarUpdateListener(WeightedPAutomaton<N, D, W> fa) {
      aut = fa;
    }

    @Override
    public void onRuleAdded(final Rule<N, D, W> rule) {
      if (rule instanceof NormalRule) {
        fa.registerListener(new HandleNormalListener((NormalRule) rule));
      } else if (rule instanceof PushRule) {
        fa.registerListener(new HandlePushListener((PushRule) rule));
      } else if (rule instanceof PopRule) {
        fa.registerListener(
            new HandlePopListener(rule.getS1(), rule.getL1(), rule.getS2(), rule.getWeight()));
      }
    }

    @Override
    public int hashCode() {
      final int prime = 31;
      int result = 1;
      result = prime * result + ((aut == null) ? 0 : aut.hashCode());
      return result;
    }

    @Override
    public boolean equals(Object obj) {
      if (this == obj) return true;
      if (obj == null) return false;
      if (getClass() != obj.getClass()) return false;
      PostStarUpdateListener other = (PostStarUpdateListener) obj;
      if (aut == null) {
        return other.aut == null;
      } else return aut.equals(other.aut);
    }
  }

  private class UpdateTransitivePopListener extends WPAStateListener<N, D, W> {

    private final D start;
    private final N label;
    private final W newWeight;

    public UpdateTransitivePopListener(D start, N label, D target, W newWeight) {
      super(target);
      this.start = start;
      this.label = label;
      this.newWeight = newWeight;
    }

    @Override
    public void onOutTransitionAdded(Transition<N, D> t, W w, WeightedPAutomaton<N, D, W> aut) {
      W extendWith = (W) w.extendWith(newWeight);
      update(new Transition<>(start, t.getLabel(), t.getTarget()), extendWith);
    }

    @Override
    public void onInTransitionAdded(Transition<N, D> t, W w, WeightedPAutomaton<N, D, W> aut) {}

    @Override
    public int hashCode() {
      final int prime = 31;
      int result = super.hashCode();
      result = prime * result + ((start == null) ? 0 : start.hashCode());
      result = prime * result + ((newWeight == null) ? 0 : newWeight.hashCode());
      result = prime * result + ((label == null) ? 0 : label.hashCode());
      return result;
    }

    @Override
    public boolean equals(Object obj) {
      if (this == obj) return true;
      if (!super.equals(obj)) return false;
      if (getClass() != obj.getClass()) return false;
      UpdateTransitivePopListener other = (UpdateTransitivePopListener) obj;
      if (start == null) {
        if (other.start != null) return false;
      } else if (!start.equals(other.start)) return false;
      if (newWeight == null) {
        if (other.newWeight != null) return false;
      } else if (!newWeight.equals(other.newWeight)) return false;
      if (label == null) {
        return other.label == null;
      } else return label.equals(other.label);
    }
  }

  private class HandlePopListener extends WPAStateListener<N, D, W> {
    private final N popLabel;
    private final D targetState;
    private final W ruleWeight;

    public HandlePopListener(D state, N popLabel, D targetState, W ruleWeight) {
      super(state);
      this.targetState = targetState;
      this.popLabel = popLabel;
      this.ruleWeight = ruleWeight;
    }

    @Override
    public void onOutTransitionAdded(
        final Transition<N, D> t, W weight, WeightedPAutomaton<N, D, W> aut) {
      if (t.getLabel().accepts(popLabel) || popLabel.accepts(t.getLabel())) {
        if (fa.isGeneratedState(t.getTarget())) {
          if (popLabel instanceof Empty) {
            throw new RuntimeException("IllegalState");
          }
          final W newWeight = (W) weight.extendWith(ruleWeight);
          update(new Transition<>(targetState, fa.epsilon(), t.getTarget()), newWeight);
          fa.registerListener(
              new UpdateTransitivePopListener(targetState, t.getLabel(), t.getTarget(), newWeight));
          aut.registerSummaryEdge(t);
        } else if (fa.isUnbalancedState(t.getTarget())) {
          if (popLabel instanceof Empty) {
            throw new RuntimeException("IllegalState");
          }
          final W newWeight = (W) weight.extendWith(ruleWeight);
          //                    fa.registerListener(new UpdateTransitivePopListener(
          //                       targetState, t.getTarget(), newWeight));
          fa.unbalancedPop(targetState, t, weight);
        }
      }
      if (t.getLabel() instanceof Empty) {
        fa.registerListener(
            new HandlePopListener(t.getTarget(), popLabel, targetState, ruleWeight));
      }
    }

    @Override
    public void onInTransitionAdded(
        Transition<N, D> t, W weight, WeightedPAutomaton<N, D, W> aut) {}

    @Override
    public int hashCode() {
      final int prime = 31;
      int result = super.hashCode();
      result = prime * result + ((popLabel == null) ? 0 : popLabel.hashCode());
      result = prime * result + ((ruleWeight == null) ? 0 : ruleWeight.hashCode());
      result = prime * result + ((targetState == null) ? 0 : targetState.hashCode());
      return result;
    }

    @Override
    public boolean equals(Object obj) {
      if (this == obj) return true;
      if (!super.equals(obj)) return false;
      if (getClass() != obj.getClass()) return false;
      HandlePopListener other = (HandlePopListener) obj;
      if (popLabel == null) {
        if (other.popLabel != null) return false;
      } else if (!popLabel.equals(other.popLabel)) return false;
      if (ruleWeight == null) {
        if (other.ruleWeight != null) return false;
      } else if (!ruleWeight.equals(other.ruleWeight)) return false;
      if (targetState == null) {
        return other.targetState == null;
      } else return targetState.equals(other.targetState);
    }
  }

  private class HandleNormalListener extends WPAStateListener<N, D, W> {
    private final NormalRule<N, D, W> rule;

    public HandleNormalListener(NormalRule<N, D, W> rule) {
      super(rule.getS1());
      this.rule = rule;
    }

    @Override
    public void onOutTransitionAdded(
        final Transition<N, D> t, W weight, WeightedPAutomaton<N, D, W> aut) {
      if (t.getLabel().equals(rule.getL1()) || rule.getL1() instanceof Wildcard) {
        W newWeight = (W) weight.extendWith(rule.getWeight());
        D p = rule.getS2();
        N l2 = rule.getL2();
        if (l2 instanceof ExclusionWildcard) {
          ExclusionWildcard<N> ex = (ExclusionWildcard<N>) l2;
          if (t.getLabel().equals(ex.excludes())) return;
        }
        if (l2 instanceof Wildcard) {
          l2 = t.getLabel();
          if (l2.equals(fa.epsilon())) return;
        }
        if (!rule.canBeApplied(t, weight)) {
          return;
        }
        update(new Transition<N, D>(p, l2, t.getTarget()), newWeight);
      }
    }

    @Override
    public void onInTransitionAdded(
        Transition<N, D> t, W weight, WeightedPAutomaton<N, D, W> aut) {}

    @Override
    public int hashCode() {
      final int prime = 31;
      int result = super.hashCode();
      result = prime * result + ((rule == null) ? 0 : rule.hashCode());
      return result;
    }

    @Override
    public boolean equals(Object obj) {
      if (this == obj) return true;
      if (!super.equals(obj)) return false;
      if (getClass() != obj.getClass()) return false;
      HandleNormalListener other = (HandleNormalListener) obj;
      if (rule == null) {
        return other.rule == null;
      } else return rule.equals(other.rule);
    }
  }

  private class HandlePushListener extends WPAStateListener<N, D, W> {
    private final PushRule<N, D, W> rule;

    public HandlePushListener(PushRule<N, D, W> rule) {
      super(rule.getS1());
      this.rule = rule;
    }

    @Override
    public void onOutTransitionAdded(
        final Transition<N, D> t, W weight, final WeightedPAutomaton<N, D, W> aut) {
      if (t.getLabel().equals(rule.getL1()) || rule.getL1() instanceof Wildcard) {
        if (rule.getCallSite() instanceof Wildcard) {
          if (t.getLabel().equals(fa.epsilon())) return;
        }
        final D p = rule.getS2();
        final N gammaPrime = rule.getL2();
        final D irState = fa.createState(p, gammaPrime);
        final N transitionLabel =
            (rule.getCallSite() instanceof Wildcard ? t.getLabel() : rule.getCallSite());
        final Transition<N, D> callSiteTransition =
            new Transition<N, D>(irState, transitionLabel, t.getTarget());
        final Transition<N, D> calleeTransition = new Transition<N, D>(p, gammaPrime, irState);
        W weightAtCallsite = (W) weight.extendWith(rule.getWeight());
        update(callSiteTransition, weightAtCallsite);
        if (!fa.nested()) {
          update(calleeTransition, fa.getOne());
        } else {
          if (!fa.isGeneratedState(irState)) throw new RuntimeException("State must be generated");
          final WeightedPAutomaton<N, D, W> summary = summaryOf(irState, aut);
          summary.addWeightForTransition(calleeTransition, fa.getOne());
          summary.registerListener(
              new WPAUpdateListener<N, D, W>() {

                @Override
                public void onWeightAdded(
                    Transition<N, D> t, W w, WeightedPAutomaton<N, D, W> innerAut) {
                  if ((t.getLabel().equals(fa.epsilon()) && t.getTarget().equals(irState))) {
                    update(t, w);

                    W newWeight = getWeightFor(callSiteTransition);
                    update(
                        new Transition<N, D>(
                            t.getStart(),
                            callSiteTransition.getLabel(),
                            callSiteTransition.getTarget()),
                        (W) newWeight.extendWith(w));
                  }
                }
              });
        }
      }
    }

    @Override
    public void onInTransitionAdded(
        Transition<N, D> t, W weight, WeightedPAutomaton<N, D, W> aut) {}

    @Override
    public int hashCode() {
      final int prime = 31;
      int result = super.hashCode();
      result = prime * result + ((rule == null) ? 0 : rule.hashCode());
      return result;
    }

    @Override
    public boolean equals(Object obj) {
      if (this == obj) return true;
      if (!super.equals(obj)) return false;
      if (getClass() != obj.getClass()) return false;
      HandlePushListener other = (HandlePushListener) obj;
      if (rule == null) {
        return other.rule == null;
      } else return rule.equals(other.rule);
    }
  }

  private void update(Transition<N, D> trans, W weight) {
    automatonFor(trans).addWeightForTransition(trans, weight);
  }

  private W getWeightFor(Transition<N, D> trans) {
    return automatonFor(trans).getWeightFor(trans);
  }

  /**
   * The automaton that holds a transition. With summaries, a transition belongs to the summary of
   * its target state. A generated state gets its summary on first use; any other state without a
   * summary belongs to {@link #fa}. The home of a transition must not change, or its weight is
   * looked up where it was never stored.
   */
  private WeightedPAutomaton<N, D, W> automatonFor(Transition<N, D> trans) {
    if (!fa.nested()) {
      return fa;
    }
    D target = trans.getTarget();
    if (fa.isGeneratedState(target)) {
      return summaryOf(target, fa);
    }
    WeightedPAutomaton<N, D, W> summary = getSummaryAutomaton(target);
    return summary != null ? summary : fa;
  }

  /**
   * The summary of a generated state, created on first use. A summary another query created is
   * nested into {@code context}, so that listeners on it see the summary's transitions.
   */
  private WeightedPAutomaton<N, D, W> summaryOf(D state, WeightedPAutomaton<N, D, W> context) {
    WeightedPAutomaton<N, D, W> summary = getSummaryAutomaton(state);
    if (summary == null) {
      summary = context.createNestedAutomaton(state);
      putSummaryAutomaton(state, summary);
      summary.setInitialAutomaton(fa);
    } else if (summary != fa) {
      context.addNestedAutomaton(summary);
    }
    return summary;
  }

  public abstract void putSummaryAutomaton(D target, WeightedPAutomaton<N, D, W> aut);

  public abstract WeightedPAutomaton<N, D, W> getSummaryAutomaton(D target);
}
