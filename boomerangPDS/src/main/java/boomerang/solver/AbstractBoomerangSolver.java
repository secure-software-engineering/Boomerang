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
package boomerang.solver;

import boomerang.Query;
import boomerang.callgraph.BackwardsObservableICFG;
import boomerang.callgraph.CallerListener;
import boomerang.callgraph.ObservableICFG;
import boomerang.controlflowgraph.ObservableControlFlowGraph;
import boomerang.options.BoomerangOptions;
import boomerang.scope.AllocVal;
import boomerang.scope.ControlFlowGraph;
import boomerang.scope.ControlFlowGraph.Edge;
import boomerang.scope.DataFlowScope;
import boomerang.scope.Field;
import boomerang.scope.Method;
import boomerang.scope.Statement;
import boomerang.scope.Type;
import boomerang.scope.Val;
import boomerang.scope.fields.EmptyField;
import boomerang.scope.fields.EpsilonField;
import boomerang.scope.fields.ExclusionWildcardField;
import boomerang.scope.fields.WildcardField;
import boomerang.util.RegExAccessPath;
import com.google.common.collect.HashBasedTable;
import com.google.common.collect.HashMultimap;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Multimap;
import com.google.common.collect.Table;
import com.google.common.collect.Tables;
import java.util.AbstractMap;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import org.slf4j.LoggerFactory;
import pathexpression.IRegEx;
import sync.pds.solver.EmptyStackWitnessListener;
import sync.pds.solver.SyncPDSSolver;
import sync.pds.solver.WitnessListener;
import sync.pds.solver.nodes.GeneratedState;
import sync.pds.solver.nodes.INode;
import sync.pds.solver.nodes.Node;
import sync.pds.solver.nodes.SingleNode;
import wpds.impl.NestedWeightedPAutomatons;
import wpds.impl.NormalRule;
import wpds.impl.Rule;
import wpds.impl.Transition;
import wpds.impl.Weight;
import wpds.impl.WeightedPAutomaton;
import wpds.impl.WeightedPushdownSystem;
import wpds.interfaces.State;
import wpds.interfaces.WPAUpdateListener;

public abstract class AbstractBoomerangSolver<W extends Weight>
    extends SyncPDSSolver<ControlFlowGraph.Edge, Val, Field, W> {
  private static final org.slf4j.Logger LOGGER =
      LoggerFactory.getLogger(AbstractBoomerangSolver.class);

  protected final ObservableICFG<Statement, Method> icfg;
  protected final ObservableControlFlowGraph cfg;
  protected boolean INTERPROCEDURAL = true;
  protected final Map<
          Entry<INode<Node<ControlFlowGraph.Edge, Val>>, Field>,
          INode<Node<ControlFlowGraph.Edge, Val>>>
      generatedFieldState;
  private final Multimap<Method, Transition<Field, INode<Node<ControlFlowGraph.Edge, Val>>>>
      perMethodFieldTransitions = HashMultimap.create();
  private final Multimap<Method, MethodBasedFieldTransitionListener<W>>
      perMethodFieldTransitionsListener = HashMultimap.create();
  protected Multimap<
          ControlFlowGraph.Edge, Transition<Field, INode<Node<ControlFlowGraph.Edge, Val>>>>
      perStatementFieldTransitions = HashMultimap.create();
  private final Multimap<ControlFlowGraph.Edge, ControlFlowEdgeBasedFieldTransitionListener<W>>
      perStatementFieldTransitionsListener = HashMultimap.create();
  private final HashBasedTable<
          ControlFlowGraph.Edge, Transition<ControlFlowGraph.Edge, INode<Val>>, W>
      perStatementCallTransitions = HashBasedTable.create();
  private final Multimap<ControlFlowGraph.Edge, ControlFlowEdgeBasedCallTransitionListener<W>>
      perStatementCallTransitionsListener = HashMultimap.create();
  private final Multimap<Method, UnbalancedDataFlow<W>> unbalancedDataFlows = HashMultimap.create();
  private final Multimap<Method, UnbalancedDataFlowListener> unbalancedDataFlowListeners =
      HashMultimap.create();
  protected final DataFlowScope dataFlowScope;
  protected final BoomerangOptions options;
  protected final Type type;
  private Table<Edge, Val, W> edgeValWeightTable;
  private int edgeValWeightTableVersion;
  private Table<Statement, Val, W> statementValWeightTable;
  private int statementValWeightTableVersion;

  public AbstractBoomerangSolver(
      ObservableICFG<Statement, Method> icfg,
      ObservableControlFlowGraph cfg,
      Map<Entry<INode<Node<Edge, Val>>, Field>, INode<Node<Edge, Val>>> genField,
      BoomerangOptions options,
      NestedWeightedPAutomatons<ControlFlowGraph.Edge, INode<Val>, W> callSummaries,
      NestedWeightedPAutomatons<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W> fieldSummaries,
      DataFlowScope scope,
      Type propagationType) {
    super(
        !(icfg instanceof BackwardsObservableICFG) && options.callSummaries(),
        callSummaries,
        options.fieldSummaries(),
        fieldSummaries,
        options.maxCallDepth(),
        options.maxFieldDepth(),
        options.maxUnbalancedCallDepth(),
        options.isFieldSensitive(),
        options.isContextSensitive());
    this.options = options;
    this.icfg = icfg;
    this.cfg = cfg;
    this.dataFlowScope = scope;
    this.type = propagationType;
    this.fieldAutomaton.registerListener(
        (t, w, aut) -> {
          addTransitionToMethod(t.getStart().fact().stmt().getStart().getMethod(), t);
          addTransitionToMethod(t.getTarget().fact().stmt().getStart().getMethod(), t);
          addTransitionToStatement(t.getStart().fact().stmt(), t);
        });
    this.callAutomaton.registerListener(
        (t, w, aut) -> addCallTransitionToStatement(t.getLabel(), t, w));
    this.callAutomaton.registerListener(new UnbalancedListener());
    this.generatedFieldState = genField;
  }

  public boolean reachesNodeWithEmptyField(Node<Edge, Val> node) {
    for (Transition<Field, INode<Node<Edge, Val>>> t : getFieldAutomaton().getTransitions()) {
      if (t.getStart() instanceof GeneratedState) {
        continue;
      }
      if (t.getStart().fact().equals(node) && t.getLabel().equals(EmptyField.getInstance())) {
        return true;
      }
    }
    return false;
  }

  private class UnbalancedListener
      implements WPAUpdateListener<ControlFlowGraph.Edge, INode<Val>, W> {

    @Override
    public void onWeightAdded(
        Transition<Edge, INode<Val>> t, W w, WeightedPAutomaton<Edge, INode<Val>, W> aut) {
      if (t.getLabel().equals(ControlFlowGraph.Edge.epsilon())) return;
      if (icfg.isExitStmt(
          (AbstractBoomerangSolver.this instanceof ForwardBoomerangSolver
              ? t.getLabel().getTarget()
              : t.getLabel().getStart()))) {
        Statement exitStmt = t.getLabel().getTarget();
        Method callee = exitStmt.getMethod();
        callAutomaton.registerListener(
            initialState -> {
              if (initialState.equals(t.getTarget())) {
                addPotentialUnbalancedFlow(callee, t, w);
              }
            });
      }
    }
  }

  public INode<Node<ControlFlowGraph.Edge, Val>> createQueryNodeField(Query query) {
    return new SingleNode<>(
        /* TODO Replace by new designated type */ new Node<>(
            query.cfgEdge(), query.asNode().fact().asUnbalanced(query.cfgEdge())));
  }

  public void syncedEmptyStackReachable(
      final Node<Edge, Val> sourceNode, final EmptyStackWitnessListener<Edge, Val> listener) {
    syncedReachable(
        sourceNode,
        new WitnessListener<>() {
          final Multimap<Val, Node<Edge, Val>> potentialFieldCandidate = HashMultimap.create();
          final Set<Val> potentialCallCandidate = new LinkedHashSet<>();

          @Override
          public void fieldWitness(Transition<Field, INode<Node<Edge, Val>>> t) {
            if (t.getTarget() instanceof GeneratedState) return;
            if (!t.getLabel().equals(emptyField())) return;
            Node<ControlFlowGraph.Edge, Val> targetFact =
                new Node<>(
                    t.getTarget().fact().stmt(), t.getTarget().fact().fact().asUnbalanced(null));
            if (!potentialFieldCandidate.put(targetFact.fact(), targetFact)) return;
            if (potentialCallCandidate.contains(targetFact.fact())) {
              listener.witnessFound(targetFact);
            }
          }

          @Override
          public void callWitness(Transition<ControlFlowGraph.Edge, INode<Val>> t) {
            Val targetFact = t.getTarget().fact();

            if (targetFact instanceof AllocVal) {
              targetFact = ((AllocVal) targetFact).getDelegate();

              if (!potentialCallCandidate.add(targetFact)) return;
              if (potentialFieldCandidate.containsKey(targetFact)) {
                for (Node<ControlFlowGraph.Edge, Val> w : potentialFieldCandidate.get(targetFact)) {
                  listener.witnessFound(w);
                }
              }
            }
          }
        });
  }

  public void syncedReachable(
      final Node<ControlFlowGraph.Edge, Val> sourceNode,
      final WitnessListener<ControlFlowGraph.Edge, Val, Field> listener) {
    registerListener(
        reachableNode -> {
          if (!reachableNode.equals(sourceNode)) return;
          fieldAutomaton.registerListener(
              (t, w, aut) -> {
                if (t.getStart() instanceof GeneratedState) return;
                if (!t.getStart().fact().equals(sourceNode)) return;
                listener.fieldWitness(t);
              });
          callAutomaton.registerListener(
              (t, w, aut) -> {
                if (t.getStart() instanceof GeneratedState) return;
                if (!t.getStart().fact().equals(sourceNode.fact())) return;
                if (!t.getLabel().equals(sourceNode.stmt())) return;
                if (callAutomaton.isUnbalancedState(t.getTarget())) {
                  listener.callWitness(t);
                }
              });
        });
  }

  public Table<Edge, Val, W> asEdgeValWeightTable() {
    WeightedPAutomaton<Edge, INode<Val>, W> callAut = getCallAutomaton();
    Map<Transition<Edge, INode<Val>>, W> finalWeights = callAut.getTransitionsToFinalWeights();
    int version = callAut.getFinalWeightsVersion();
    if (edgeValWeightTable != null && edgeValWeightTableVersion == version) {
      return edgeValWeightTable;
    }

    final Table<Edge, Val, W> results = HashBasedTable.create();
    for (Entry<Transition<Edge, INode<Val>>, W> e : finalWeights.entrySet()) {
      Transition<Edge, INode<Val>> t = e.getKey();
      W w = e.getValue();
      if (t.getLabel().equals(ControlFlowGraph.Edge.epsilon())) continue;
      if (t.getStart().fact().isLocal()
          && !t.getLabel().getMethod().equals(t.getStart().fact().m())) continue;
      results.put(t.getLabel(), t.getStart().fact(), w);
    }

    edgeValWeightTable = Tables.unmodifiableTable(results);
    edgeValWeightTableVersion = version;
    return edgeValWeightTable;
  }

  public Table<Statement, Val, W> asStatementValWeightTable() {
    WeightedPAutomaton<Edge, INode<Val>, W> callAut = getCallAutomaton();
    Map<Transition<Edge, INode<Val>>, W> finalWeights = callAut.getTransitionsToFinalWeights();
    int version = callAut.getFinalWeightsVersion();
    if (statementValWeightTable != null && statementValWeightTableVersion == version) {
      return statementValWeightTable;
    }

    Table<Statement, Val, W> results = HashBasedTable.create();
    for (Entry<Transition<Edge, INode<Val>>, W> e : finalWeights.entrySet()) {
      Transition<Edge, INode<Val>> t = e.getKey();
      W w = e.getValue();

      if (t.getLabel().equals(ControlFlowGraph.Edge.epsilon())) continue;
      if (t.getStart().fact().isLocal()
          && !t.getLabel().getMethod().equals(t.getStart().fact().m())) continue;

      results.put(t.getLabel().getStart(), t.getStart().fact(), w);

      if (icfg.isExitStmt(t.getLabel().getTarget())) {
        results.put(t.getLabel().getTarget(), t.getStart().fact(), w);
      }
    }

    statementValWeightTable = Tables.unmodifiableTable(results);
    statementValWeightTableVersion = version;
    return statementValWeightTable;
  }

  protected void addPotentialUnbalancedFlow(
      Method callee, Transition<ControlFlowGraph.Edge, INode<Val>> trans, W weight) {
    if (unbalancedDataFlows.put(callee, new UnbalancedDataFlow<>(callee, trans))) {
      Collection<UnbalancedDataFlowListener> existingListeners =
          Lists.newArrayList(unbalancedDataFlowListeners.get(callee));
      for (UnbalancedDataFlowListener l : existingListeners) {
        propagateUnbalancedToCallSite(l.getCallSiteEdge(), trans);
      }
    }

    if (forceUnbalanced(trans.getTarget(), callAutomaton.getUnbalancedStartOf(trans.getTarget()))) {
      icfg.addCallerListener(
          new CallerListener<>() {

            @Override
            public Method getObservedCallee() {
              return callee;
            }

            @Override
            public void onCallerAdded(Statement n, Method m) {
              propagateUnbalancedToCallSite(n, trans);
            }
          });
    }
  }

  protected boolean forceUnbalanced(INode<Val> iNode, Collection<INode<Val>> collection) {
    return false;
  }

  public void allowUnbalanced(Method callee, Statement callSite) {
    if (dataFlowScope.isExcluded(callee)) {
      return;
    }
    UnbalancedDataFlowListener l = new UnbalancedDataFlowListener(callee, callSite);
    if (unbalancedDataFlowListeners.put(callee, l)) {
      LOGGER.trace("Allowing unbalanced propagation from {} to {} of {}", callee, callSite, this);
      for (UnbalancedDataFlow<W> e : Lists.newArrayList(unbalancedDataFlows.get(callee))) {
        propagateUnbalancedToCallSite(callSite, e.getReturningTransition());
      }
    }
  }

  protected void onMatchingCallSiteCalleePair(
      Statement callSite, Method method, Runnable callback) {
    icfg.addCallerListener(
        new CallerListener<>() {
          private boolean isCallbackExecuted = false;

          @Override
          public Method getObservedCallee() {
            return method;
          }

          @Override
          public void onCallerAdded(Statement statement, Method method) {
            if (!isCallbackExecuted && callSite.equals(statement)) {
              isCallbackExecuted = true;
              callback.run();
            }
          }
        });
  }

  protected abstract void propagateUnbalancedToCallSite(
      Statement callSiteEdge, Transition<ControlFlowGraph.Edge, INode<Val>> transInCallee);

  @Override
  protected boolean preventCallTransitionAdd(
      Transition<ControlFlowGraph.Edge, INode<Val>> t, W weight) {
    return false;
  }

  @Override
  public void addCallRule(final Rule<ControlFlowGraph.Edge, INode<Val>, W> rule) {
    if (rule instanceof NormalRule) {
      if (rule.getL1().equals(rule.getL2()) && rule.getS1().equals(rule.getS2())) return;
    }
    super.addCallRule(rule);
  }

  @Override
  public void addFieldRule(final Rule<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W> rule) {
    if (rule instanceof NormalRule) {
      if (rule.getL1().equals(rule.getL2()) && rule.getS1().equals(rule.getS2())) return;
    }
    super.addFieldRule(rule);
  }

  private void addTransitionToMethod(Method method, Transition<Field, INode<Node<Edge, Val>>> t) {
    if (perMethodFieldTransitions.put(method, t)) {
      for (MethodBasedFieldTransitionListener<W> l :
          Lists.newArrayList(perMethodFieldTransitionsListener.get(method))) {
        l.onAddedTransition(t);
      }
    }
  }

  public void registerFieldTransitionListener(MethodBasedFieldTransitionListener<W> l) {
    if (perMethodFieldTransitionsListener.put(l.getMethod(), l)) {
      for (Transition<Field, INode<Node<ControlFlowGraph.Edge, Val>>> t :
          Lists.newArrayList(perMethodFieldTransitions.get(l.getMethod()))) {
        l.onAddedTransition(t);
      }
    }
  }

  private void addTransitionToStatement(
      ControlFlowGraph.Edge s, Transition<Field, INode<Node<ControlFlowGraph.Edge, Val>>> t) {
    if (perStatementFieldTransitions.put(s, t)) {
      for (ControlFlowEdgeBasedFieldTransitionListener<W> l :
          Lists.newArrayList(perStatementFieldTransitionsListener.get(s))) {
        l.onAddedTransition(t);
      }
    }
  }

  public void registerStatementFieldTransitionListener(
      ControlFlowEdgeBasedFieldTransitionListener<W> l) {
    if (perStatementFieldTransitionsListener.put(l.getCfgEdge(), l)) {
      for (Transition<Field, INode<Node<ControlFlowGraph.Edge, Val>>> t :
          Lists.newArrayList(perStatementFieldTransitions.get(l.getCfgEdge()))) {
        l.onAddedTransition(t);
      }
    }
  }

  private void addCallTransitionToStatement(Edge s, Transition<Edge, INode<Val>> t, W w) {
    W put = perStatementCallTransitions.get(s, t);
    if (put != null) {
      W combineWith = (W) put.combineWith(w);
      if (!combineWith.equals(put)) {
        perStatementCallTransitions.put(s, t, combineWith);
        for (ControlFlowEdgeBasedCallTransitionListener<W> l :
            Lists.newArrayList(perStatementCallTransitionsListener.get(s))) {
          l.onAddedTransition(t, w);
        }
      }
    } else {
      perStatementCallTransitions.put(s, t, w);
      for (ControlFlowEdgeBasedCallTransitionListener<W> l :
          Lists.newArrayList(perStatementCallTransitionsListener.get(s))) {
        l.onAddedTransition(t, w);
      }
    }
  }

  public void registerStatementCallTransitionListener(
      ControlFlowEdgeBasedCallTransitionListener<W> l) {
    if (perStatementCallTransitionsListener.put(l.getControlFlowEdge(), l)) {
      Map<Transition<ControlFlowGraph.Edge, INode<Val>>, W> row =
          perStatementCallTransitions.row(l.getControlFlowEdge());
      for (Entry<Transition<ControlFlowGraph.Edge, INode<Val>>, W> t :
          Lists.newArrayList(row.entrySet())) {
        l.onAddedTransition(t.getKey(), t.getValue());
      }
    }
  }

  public INode<Node<ControlFlowGraph.Edge, Val>> generateFieldState(
      final INode<Node<ControlFlowGraph.Edge, Val>> d, final Field loc) {
    Entry<INode<Node<ControlFlowGraph.Edge, Val>>, Field> e = new AbstractMap.SimpleEntry<>(d, loc);
    if (!generatedFieldState.containsKey(e)) {
      generatedFieldState.put(e, new GeneratedState<>(d, loc));
    }
    return generatedFieldState.get(e);
  }

  protected abstract Collection<? extends State> computeReturnFlow(
      Method method, Statement curr, Val value);

  protected void returnFlow(Method method, Node<ControlFlowGraph.Edge, Val> currNode) {
    Val value = currNode.fact();

    Collection<? extends State> outFlow =
        computeReturnFlow(method, currNode.stmt().getTarget(), value);

    for (State s : outFlow) {
      propagate(currNode, s);
    }
  }

  protected abstract Collection<State> computeNormalFlow(
      Method method, Edge currEdge, Edge nextEdge, Val value);

  @Override
  public Field epsilonField() {
    return EpsilonField.getInstance();
  }

  @Override
  public Field emptyField() {
    return EmptyField.getInstance();
  }

  @Override
  public ControlFlowGraph.Edge epsilonStmt() {
    return ControlFlowGraph.Edge.epsilon();
  }

  @Override
  protected boolean isInSameMethod(Edge stmt, Edge otherStmt) {
    return stmt.getMethod().equals(otherStmt.getMethod());
  }

  private final Set<Method> contextInsensitiveCallees = new HashSet<>();

  @Override
  protected void onContextInsensitiveExit(Edge exitStmt) {
    Method callee = exitStmt.getMethod();
    if (!contextInsensitiveCallees.add(callee)) {
      return;
    }
    icfg.addCallerListener(
        new CallerListener<>() {
          @Override
          public Method getObservedCallee() {
            return callee;
          }

          @Override
          public void onCallerAdded(Statement callSite, Method caller) {
            if (!dataFlowScope.isExcluded(caller)) {
              addContextInsensitiveCallSites(callSite, exitStmt);
            }
          }
        });
  }

  /**
   * Reports the edges at a call site that {@link #applyCallSummary} expects for a context
   * insensitive return from the callee.
   */
  protected abstract void addContextInsensitiveCallSites(Statement callSite, Edge stmtInCallee);

  @Override
  public Field fieldWildCard() {
    return WildcardField.getInstance();
  }

  @Override
  public Field exclusionFieldWildCard(Field exclusion) {
    return ExclusionWildcardField.getInstance(exclusion);
  }

  public WeightedPAutomaton<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W> getFieldAutomaton() {
    return fieldAutomaton;
  }

  public WeightedPAutomaton<ControlFlowGraph.Edge, INode<Val>, W> getCallAutomaton() {
    return callAutomaton;
  }

  public WeightedPushdownSystem<ControlFlowGraph.Edge, INode<Val>, W> getCallPDS() {
    return callingPDS;
  }

  public WeightedPushdownSystem<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W> getFieldPDS() {
    return fieldPDS;
  }

  public int getNumberOfRules() {
    return callingPDS.getAllRules().size() + fieldPDS.getAllRules().size();
  }

  @Override
  protected boolean preventFieldTransitionAdd(
      Transition<Field, INode<Node<ControlFlowGraph.Edge, Val>>> t, W weight) {
    if (t.getStart().equals(t.getTarget()) && t.getLabel().equals(EmptyField.getInstance())) {
      LOGGER.warn("Prevented illegal edge addition of {}", t);
      return true;
    }

    return false;
  }

  public Map<RegExAccessPath, W> getResultsAt(ControlFlowGraph.Edge edge) {
    final Map<RegExAccessPath, W> results = Maps.newHashMap();
    fieldAutomaton.registerListener(
        (t, w, aut) -> {
          if (t.getStart() instanceof GeneratedState) {
            return;
          }
          if (t.getStart().fact().stmt().equals(edge)) {
            for (INode<Node<ControlFlowGraph.Edge, Val>> initState :
                fieldAutomaton.getInitialStates()) {
              IRegEx<Field> regEx = fieldAutomaton.toRegEx(t.getStart(), initState);

              results.put(new RegExAccessPath(t.getStart().fact().fact(), regEx), w);
            }
          }
        });
    return results;
  }

  public Table<Edge, RegExAccessPath, W> getResults(Method m) {
    final Table<Edge, RegExAccessPath, W> results = HashBasedTable.create();
    LOGGER.debug("Start extracting results from {}", this);
    fieldAutomaton.registerListener(
        (t, w, aut) -> {
          if (t.getStart() instanceof GeneratedState) {
            return;
          }
          if (t.getStart().fact().stmt().getStart().getMethod().equals(m)) {
            for (INode<Node<ControlFlowGraph.Edge, Val>> initState :
                fieldAutomaton.getInitialStates()) {
              IRegEx<Field> regEx = fieldAutomaton.toRegEx(t.getStart(), initState);
              AbstractBoomerangSolver.this.callAutomaton.registerListener(
                  (callT, w1, aut1) -> {
                    if (callT.getStart().fact().equals(t.getStart().fact().fact())
                        && callT.getLabel().equals(t.getStart().fact().stmt())) {
                      results.put(
                          t.getStart().fact().stmt(),
                          new RegExAccessPath(t.getStart().fact().fact(), regEx),
                          w1);
                    }
                  });
            }
          }
        });
    LOGGER.debug("End extracted results from {}", this);
    return results;
  }

  public void debugFieldAutomaton(ControlFlowGraph.Edge edge) {
    fieldAutomaton.registerListener(
        (t, w, aut) -> {
          if (t.getStart() instanceof GeneratedState) {
            return;
          }
          if (t.getStart().fact().stmt().equals(edge)) {
            for (INode<Node<ControlFlowGraph.Edge, Val>> initState :
                fieldAutomaton.getInitialStates()) {
              IRegEx<Field> regEx = fieldAutomaton.toRegEx(t.getStart(), initState);
              LOGGER.debug(t.getStart().fact().fact() + " " + regEx);
            }
          }
        });
  }

  public void unregisterAllListeners() {
    this.callAutomaton.unregisterAllListeners();
    this.fieldAutomaton.unregisterAllListeners();
    this.perMethodFieldTransitionsListener.clear();
    this.perStatementCallTransitionsListener.clear();
    this.perStatementFieldTransitionsListener.clear();
    this.unbalancedDataFlowListeners.clear();
    this.unbalancedDataFlows.clear();
    this.callingPDS.unregisterAllListeners();
    this.fieldPDS.unregisterAllListeners();
  }

  private static class UnbalancedDataFlow<W> {

    private final Method callee;
    private final Transition<ControlFlowGraph.Edge, INode<Val>> trans;

    public UnbalancedDataFlow(Method callee, Transition<ControlFlowGraph.Edge, INode<Val>> trans) {
      this.callee = callee;
      this.trans = trans;
    }

    public Transition<ControlFlowGraph.Edge, INode<Val>> getReturningTransition() {
      return trans;
    }

    @Override
    public int hashCode() {
      final int prime = 31;
      int result = 1;
      result = prime * result + ((callee == null) ? 0 : callee.hashCode());
      result = prime * result + ((trans == null) ? 0 : trans.hashCode());
      return result;
    }

    @Override
    public boolean equals(Object obj) {
      if (this == obj) return true;
      if (obj == null) return false;
      if (getClass() != obj.getClass()) return false;
      UnbalancedDataFlow other = (UnbalancedDataFlow) obj;
      if (callee == null) {
        if (other.callee != null) return false;
      } else if (!callee.equals(other.callee)) return false;
      if (trans == null) {
        return other.trans == null;
      } else return trans.equals(other.trans);
    }
  }

  private static class UnbalancedDataFlowListener {
    private final Method callee;
    private final Statement callSite;

    public UnbalancedDataFlowListener(Method callee, Statement callSite) {
      this.callee = callee;
      this.callSite = callSite;
    }

    public Statement getCallSiteEdge() {
      return callSite;
    }

    @Override
    public int hashCode() {
      final int prime = 31;
      int result = 1;
      result = prime * result + ((callee == null) ? 0 : callee.hashCode());
      result = prime * result + ((callSite == null) ? 0 : callSite.hashCode());
      return result;
    }

    @Override
    public boolean equals(Object obj) {
      if (this == obj) return true;
      if (obj == null) return false;
      if (getClass() != obj.getClass()) return false;
      UnbalancedDataFlowListener other = (UnbalancedDataFlowListener) obj;
      if (callee == null) {
        if (other.callee != null) return false;
      } else if (!callee.equals(other.callee)) return false;
      if (callSite == null) {
        return other.callSite == null;
      } else return callSite.equals(other.callSite);
    }
  }
}
