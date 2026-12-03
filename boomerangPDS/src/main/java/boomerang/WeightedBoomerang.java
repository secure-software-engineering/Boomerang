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
package boomerang;

import boomerang.callgraph.BackwardsObservableICFG;
import boomerang.callgraph.ObservableDynamicICFG;
import boomerang.callgraph.ObservableICFG;
import boomerang.callgraph.ObservableStaticICFG;
import boomerang.controlflowgraph.DynamicCFG;
import boomerang.controlflowgraph.ObservableControlFlowGraph;
import boomerang.controlflowgraph.PredecessorListener;
import boomerang.controlflowgraph.StaticCFG;
import boomerang.controlflowgraph.SuccessorListener;
import boomerang.debugger.Debugger;
import boomerang.options.BoomerangOptions;
import boomerang.poi.AbstractPOI;
import boomerang.poi.CommonCallingContext;
import boomerang.poi.CopyAccessPathChain;
import boomerang.poi.ExecuteImportFieldStmtPOI;
import boomerang.poi.PointOfIndirection;
import boomerang.results.BackwardBoomerangResults;
import boomerang.results.ForwardBoomerangResults;
import boomerang.scope.AllocVal;
import boomerang.scope.CallGraph;
import boomerang.scope.ControlFlowGraph;
import boomerang.scope.ControlFlowGraph.Edge;
import boomerang.scope.DataFlowScope;
import boomerang.scope.EpsilonStatement;
import boomerang.scope.Field;
import boomerang.scope.FrameworkScope;
import boomerang.scope.IArrayRef;
import boomerang.scope.IInstanceFieldRef;
import boomerang.scope.Method;
import boomerang.scope.Statement;
import boomerang.scope.StaticFieldVal;
import boomerang.scope.Type;
import boomerang.scope.Val;
import boomerang.scope.fields.ArrayField;
import boomerang.scope.fields.EmptyField;
import boomerang.scope.fields.EpsilonField;
import boomerang.scope.fields.StringBasedField;
import boomerang.solver.AbstractBoomerangSolver;
import boomerang.solver.BackwardBoomerangSolver;
import boomerang.solver.ControlFlowEdgeBasedFieldTransitionListener;
import boomerang.solver.ForwardBoomerangSolver;
import boomerang.solver.Strategies;
import boomerang.stats.IBoomerangStats;
import boomerang.stats.SimpleBoomerangStats;
import boomerang.util.DefaultValueMap;
import boomerang.utils.MethodWrapper;
import com.google.common.base.Stopwatch;
import com.google.common.collect.HashBasedTable;
import com.google.common.collect.HashMultimap;
import com.google.common.collect.Lists;
import com.google.common.collect.Multimap;
import com.google.common.collect.Table;
import com.google.common.collect.Table.Cell;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sync.pds.solver.SyncPDSSolver.PDSSystem;
import sync.pds.solver.WeightFunctions;
import sync.pds.solver.nodes.GeneratedState;
import sync.pds.solver.nodes.INode;
import sync.pds.solver.nodes.Node;
import sync.pds.solver.nodes.NodeWithLocation;
import sync.pds.solver.nodes.PopNode;
import sync.pds.solver.nodes.PushNode;
import sync.pds.solver.nodes.SingleNode;
import wpds.impl.NestedWeightedPAutomatons;
import wpds.impl.Rule;
import wpds.impl.SummaryNestedWeightedPAutomatons;
import wpds.impl.Transition;
import wpds.impl.Weight;
import wpds.impl.WeightedPAutomaton;
import wpds.interfaces.WPAStateListener;
import wpds.interfaces.WPAUpdateListener;

public abstract class WeightedBoomerang<W extends Weight> {

  protected ObservableICFG<Statement, Method> icfg;
  protected ObservableControlFlowGraph cfg;
  private static final Logger LOGGER = LoggerFactory.getLogger(WeightedBoomerang.class);
  private final Map<Entry<INode<Node<Edge, Val>>, Field>, INode<Node<Edge, Val>>> genField =
      new HashMap<>();
  private long lastTick;
  private final IBoomerangStats<W> stats;
  private final Set<Method> visitedMethods = new LinkedHashSet<>();
  private final Set<SolverCreationListener<W>> solverCreationListeners = new LinkedHashSet<>();
  private final Multimap<SolverPair, ExecuteImportFieldStmtPOI<W>> poiListeners =
      HashMultimap.create();
  private final Multimap<SolverPair, INode<Node<Edge, Val>>> activatedPoi = HashMultimap.create();
  private final DefaultValueMap<ForwardQuery, ForwardBoomerangSolver<W>> queryToSolvers =
      new DefaultValueMap<>() {
        @Override
        protected ForwardBoomerangSolver<W> createItem(final ForwardQuery key) {
          final ForwardBoomerangSolver<W> solver;
          LOGGER.trace("Forward solving query: {}", key);
          forwardQueries++;
          solver = createForwardSolver(key);

          stats.registerSolver(key, solver);
          solver.getCallAutomaton().registerListener((t, w, aut) -> checkTimeout());
          solver.getFieldAutomaton().registerListener((t, w, aut) -> checkTimeout());
          onCreateSubSolver(key, solver);
          return solver;
        }
      };
  private int forwardQueries;
  private int backwardQueries;
  private final QueryGraph<W> queryGraph;
  private final DefaultValueMap<BackwardQuery, BackwardBoomerangSolver<W>> queryToBackwardSolvers =
      new DefaultValueMap<>() {
        @Override
        protected BackwardBoomerangSolver<W> createItem(BackwardQuery key) {

          if (backwardSolverIns != null) return backwardSolverIns;
          BackwardBoomerangSolver<W> backwardSolver =
              new BackwardBoomerangSolver<>(
                  bwicfg(),
                  cfg(),
                  genField,
                  key,
                  createCallSummaries(null, backwardCallSummaries),
                  createFieldSummaries(null, new SummaryNestedWeightedPAutomatons<>()),
                  frameworkScope,
                  options,
                  null) {

                @Override
                public WeightFunctions<ControlFlowGraph.Edge, Val, Field, W> getFieldWeights() {
                  return WeightedBoomerang.this.getBackwardFieldWeights();
                }

                @Override
                public WeightFunctions<ControlFlowGraph.Edge, Val, ControlFlowGraph.Edge, W>
                    getCallWeights() {
                  return WeightedBoomerang.this.getBackwardCallWeights();
                }

                @Override
                protected boolean forceUnbalanced(INode<Val> node, Collection<INode<Val>> sources) {
                  return sources.stream().anyMatch(rootQueries::contains)
                      && callAutomaton.isUnbalancedState(node);
                }

                @Override
                protected boolean preventCallTransitionAdd(
                    Transition<ControlFlowGraph.Edge, INode<Val>> t, W weight) {
                  checkTimeout();
                  return super.preventCallTransitionAdd(t, weight);
                }

                @Override
                protected boolean preventFieldTransitionAdd(
                    Transition<Field, INode<Node<ControlFlowGraph.Edge, Val>>> t, W weight) {
                  checkTimeout();
                  return super.preventFieldTransitionAdd(t, weight);
                }
              };
          backwardSolver.registerListener(
              node -> {
                Optional<AllocVal> allocNode = isAllocationNode(node.stmt(), node.fact());
                if (allocNode.isPresent()
                    || node.stmt().getStart().isArrayLoad()
                    || node.stmt().getStart().isFieldLoad()) {
                  // TODO Static fields should be covered too
                  // || node.stmt().getStart().isStaticFieldLoad()) {
                  backwardSolver
                      .getFieldAutomaton()
                      .registerListener(new EmptyFieldListener(key, node));
                }
                addVisitedMethod(node.stmt().getStart().getMethod());

                if (options.handleMaps()) {
                  handleMapsBackward(node);
                }

                if (options.trackStaticFieldAtEntryPointToClinit()) {
                  handleStaticInitializer(node, backwardSolver);
                }
              });
          backwardSolverIns = backwardSolver;
          backwardQueries++;
          return backwardSolver;
        }
      };

  private void handleStaticInitializer(
      Node<Edge, Val> node, BackwardBoomerangSolver<W> backwardSolver) {
    if (options.trackStaticFieldAtEntryPointToClinit()
        && node.fact().isStatic() // Equivalent to "node.fact() instanceof StaticFieldVal"?
        && node.fact() instanceof StaticFieldVal
        && isFirstStatementOfEntryPoint(node.stmt().getStart())) {
      StaticFieldVal fact = (StaticFieldVal) node.fact();

      /* If we reach the first statement of an entry point method, and we have
       * not found the allocation site yet, we extend the dataflow to the static
       * initializer method of the fields class
       */
      Collection<Method> entryPoints = callGraph.getEntryPoints();
      for (Method entryPoint : entryPoints) {
        if (!entryPoint.isStaticInitializer()) {
          continue;
        }

        if (entryPoint.getDeclaringClass().equals(fact.getDeclaringClass())) {
          Val newVal = fact.withNewMethod(entryPoint);

          for (Statement ep : icfg.getEndPointsOf(entryPoint)) {
            cfg.addPredsOfListener(
                new PredecessorListener(ep) {
                  @Override
                  public void getPredecessor(Statement pred) {
                    backwardSolver.addNormalFieldFlow(
                        node, new Node<>(new ControlFlowGraph.Edge(pred, ep), newVal));
                    backwardSolver.addNormalCallFlow(
                        node, new Node<>(new ControlFlowGraph.Edge(pred, ep), newVal));
                  }
                });
          }
        }
      }
    }
  }

  protected boolean isFirstStatementOfEntryPoint(Statement stmt) {
    return callGraph.getEntryPoints().contains(stmt.getMethod())
        && stmt.getMethod().getControlFlowGraph().getStartPoints().contains(stmt);
  }

  private static final MethodWrapper MAP_PUT_SIGNATURE =
      new MethodWrapper(
          "java.util.Map",
          "put",
          "java.lang.Object",
          List.of("java.lang.Object", "java.lang.Object"));
  private static final MethodWrapper MAP_GET_SIGNATURE =
      new MethodWrapper("java.util.Map", "get", "java.lang.Object", List.of("java.lang.Object"));

  protected void handleMapsBackward(Node<Edge, Val> node) {
    Statement stmt = node.stmt().getStart();
    if (stmt.isAssignStmt()
        && stmt.containsInvokeExpr()
        && stmt.getInvokeExpr().getDeclaredMethod().toMethodWrapper().equals(MAP_GET_SIGNATURE)) {
      if (stmt.getLeftOp().equals(node.fact())) {

        cfg.addPredsOfListener(
            new PredecessorListener(stmt) {
              @Override
              public void getPredecessor(Statement pred) {
                BackwardQuery bwq =
                    BackwardQuery.make(new Edge(pred, stmt), stmt.getInvokeExpr().getArg(0));
                backwardSolve(bwq);
                WeightedBoomerang.this.registerSolverCreationListener(
                    (q, solver) ->
                        solver.registerListener(
                            n -> {
                              if (n.equals(bwq.asNode()) && q instanceof ForwardQuery) {
                                AllocVal v = ((ForwardQuery) q).getAllocVal();
                                if (v.getAllocVal().isStringConstant()) {
                                  String key = v.getAllocVal().getStringValue();
                                  backwardSolverIns.propagate(
                                      node,
                                      new PushNode<>(
                                          new Edge(pred, stmt),
                                          stmt.getInvokeExpr().getBase(),
                                          StringBasedField.getInstance(key),
                                          PDSSystem.FIELDS));
                                }
                              }
                            }));
              }
            });
      }
    }
    if (stmt.containsInvokeExpr()
        && stmt.getInvokeExpr().getDeclaredMethod().toMethodWrapper().equals(MAP_PUT_SIGNATURE)) {
      if (stmt.getInvokeExpr().getBase().equals(node.fact())) {
        cfg.addPredsOfListener(
            new PredecessorListener(stmt) {
              @Override
              public void getPredecessor(Statement pred) {
                BackwardQuery bwq =
                    BackwardQuery.make(new Edge(pred, stmt), stmt.getInvokeExpr().getArg(0));
                backwardSolve(bwq);
                WeightedBoomerang.this.registerSolverCreationListener(
                    (q, solver) ->
                        solver.registerListener(
                            n -> {
                              if (n.equals(bwq.asNode()) && q instanceof ForwardQuery) {
                                AllocVal v = ((ForwardQuery) q).getAllocVal();

                                if (v.getAllocVal().isStringConstant()) {
                                  String key = v.getAllocVal().getStringValue();
                                  NodeWithLocation<Edge, Val, Field> succNode =
                                      new NodeWithLocation<>(
                                          new Edge(pred, stmt),
                                          stmt.getInvokeExpr().getArg(1),
                                          StringBasedField.getInstance(key));
                                  backwardSolverIns.propagate(
                                      node, new PopNode<>(succNode, PDSSystem.FIELDS));
                                }
                              }
                            }));
              }
            });
      }
    }
  }

  protected void handleMapsForward(ForwardBoomerangSolver<W> solver, Node<Edge, Val> node) {
    Statement stmt = node.stmt().getTarget();
    if (stmt.containsInvokeExpr()) {
      if (stmt.isAssignStmt()
          && stmt.getInvokeExpr().getDeclaredMethod().toMethodWrapper().equals(MAP_GET_SIGNATURE)) {
        if (stmt.getInvokeExpr().getBase().equals(node.fact())) {
          BackwardQuery bwq = BackwardQuery.make(node.stmt(), stmt.getInvokeExpr().getArg(0));
          backwardSolve(bwq);
          registerSolverCreationListener(
              (q, solverForKeyArg) ->
                  solverForKeyArg.registerListener(
                      n ->
                          cfg.addSuccsOfListener(
                              new SuccessorListener(stmt) {
                                @Override
                                public void getSuccessor(Statement succ) {
                                  if (n.equals(bwq.asNode()) && q instanceof ForwardQuery) {
                                    AllocVal v = ((ForwardQuery) q).getAllocVal();

                                    if (v.getAllocVal().isStringConstant()) {
                                      String key = v.getAllocVal().getStringValue();
                                      NodeWithLocation<Edge, Val, Field> succNode =
                                          new NodeWithLocation<>(
                                              new Edge(stmt, succ),
                                              stmt.getLeftOp(),
                                              StringBasedField.getInstance(key));
                                      solver.propagate(
                                          node, new PopNode<>(succNode, PDSSystem.FIELDS));
                                    }
                                  }
                                }
                              })));
        }
      }
      if (stmt.getInvokeExpr().getDeclaredMethod().toMethodWrapper().equals(MAP_PUT_SIGNATURE)) {
        if (stmt.getInvokeExpr().getArg(1).equals(node.fact())) {

          BackwardQuery bwq = BackwardQuery.make(node.stmt(), stmt.getInvokeExpr().getArg(0));
          backwardSolve(bwq);
          registerSolverCreationListener(
              (q, solverForKeyArg) ->
                  solverForKeyArg.registerListener(
                      n ->
                          cfg.addSuccsOfListener(
                              new SuccessorListener(stmt) {
                                @Override
                                public void getSuccessor(Statement succ) {
                                  if (n.equals(bwq.asNode()) && q instanceof ForwardQuery) {
                                    AllocVal v = ((ForwardQuery) q).getAllocVal();
                                    if (v.getAllocVal().isStringConstant()) {
                                      String key = v.getAllocVal().getStringValue();
                                      solver.propagate(
                                          node,
                                          new PushNode<>(
                                              new Edge(stmt, succ),
                                              stmt.getInvokeExpr().getBase(),
                                              StringBasedField.getInstance(key),
                                              PDSSystem.FIELDS));
                                    }
                                  }
                                }
                              })));
        }
      }
    }
  }

  private BackwardBoomerangSolver<W> backwardSolverIns;
  private boolean solving;

  public void checkTimeout() {
    if (options.analysisTimeout() > 0) {
      long elapsed = analysisWatch.elapsed(TimeUnit.MILLISECONDS);
      if (elapsed - lastTick > 15000) {
        LOGGER.debug(
            "Elapsed Time: {}/{}, Visited Methods {}",
            elapsed,
            options.analysisTimeout(),
            visitedMethods.size());
        LOGGER.debug("Forward / Backward Queries: {}/{}", forwardQueries, backwardQueries);

        if (LOGGER.isDebugEnabled()) {
          printElapsedTimes();
          printRules();
          printStats();
        }
        lastTick = elapsed;
      }
      if (options.analysisTimeout() < elapsed) {
        if (analysisWatch.isRunning()) analysisWatch.stop();
        throw new BoomerangTimeoutException(elapsed, stats);
      }
    }
  }

  private ObservableICFG<Statement, Method> bwicfg;
  private final NestedWeightedPAutomatons<Edge, INode<Val>, W> backwardCallSummaries =
      new SummaryNestedWeightedPAutomatons<>();
  private final NestedWeightedPAutomatons<Edge, INode<Val>, W> forwardCallSummaries =
      new SummaryNestedWeightedPAutomatons<>();
  private final DefaultValueMap<FieldWritePOI, FieldWritePOI> fieldWrites =
      new DefaultValueMap<>() {
        @Override
        protected FieldWritePOI createItem(FieldWritePOI key) {
          stats.registerFieldWritePOI(key);
          return key;
        }
      };

  protected final FrameworkScope frameworkScope;
  protected final BoomerangOptions options;
  private final Stopwatch analysisWatch = Stopwatch.createUnstarted();
  private final DataFlowScope dataFlowscope;
  private final CallGraph callGraph;
  /**
   * The start states of the backward queries that may return to any caller of their method. All
   * backward queries share one solver, so it has to tell them apart by their start states. These
   * are the first backward query and every later root query (e.g. of the call graph resolver) that
   * starts in a method of {@link #contextFreeMethods}.
   */
  private final Set<INode<Val>> rootQueries = new HashSet<>();

  /**
   * The methods in which a top-level query starts: there, no calling context is known, so a query
   * started there may return to any caller. A query started in another method was triggered by a
   * flow that entered that method from a known call site and must stay in that context.
   */
  private final Set<Method> contextFreeMethods = new HashSet<>();

  public WeightedBoomerang(FrameworkScope frameworkScope) {
    this(frameworkScope, BoomerangOptions.DEFAULT());
  }

  public WeightedBoomerang(FrameworkScope frameworkScope, BoomerangOptions options) {
    this.frameworkScope = frameworkScope;
    this.options = options;
    this.options.checkValid();

    this.callGraph = frameworkScope.getCallGraph();
    this.dataFlowscope = frameworkScope.getDataFlowScope();
    // TODO Revisit this
    this.stats = new SimpleBoomerangStats<>();

    if (options.onTheFlyControlFlow()) {
      this.cfg = new DynamicCFG();
    } else {
      this.cfg = new StaticCFG(options);
    }

    if (options.onTheFlyCallGraph()) {
      icfg =
          new ObservableDynamicICFG(
              cfg, options.getResolutionStrategy().newInstance(this, callGraph));
    } else {
      icfg = new ObservableStaticICFG(callGraph);
    }
    this.queryGraph = new QueryGraph<>(this);
  }

  protected void addVisitedMethod(Method method) {
    if (!dataFlowscope.isExcluded(method) && visitedMethods.add(method)) {
      LOGGER.trace("Reach Method: {}", method);
    }
  }

  protected Optional<AllocVal> isAllocationNode(ControlFlowGraph.Edge s, Val fact) {
    return options.allocationSite().getAllocationSite(s.getStart().getMethod(), s.getStart(), fact);
  }

  protected ForwardBoomerangSolver<W> createForwardSolver(final ForwardQuery sourceQuery) {
    final ForwardBoomerangSolver<W> solver =
        new ForwardBoomerangSolver<>(
            icfg(),
            cfg(),
            sourceQuery,
            genField,
            createCallSummaries(sourceQuery, forwardCallSummaries),
            // Generated field states do not identify their query, so each solver keeps its own
            // field summaries; a shared map lets transitions of one query reach another
            createFieldSummaries(sourceQuery, new SummaryNestedWeightedPAutomatons<>()),
            frameworkScope,
            options,
            sourceQuery.getType()) {

          @Override
          public WeightFunctions<ControlFlowGraph.Edge, Val, ControlFlowGraph.Edge, W>
              getCallWeights() {
            return WeightedBoomerang.this.getForwardCallWeights(sourceQuery);
          }

          @Override
          public WeightFunctions<ControlFlowGraph.Edge, Val, Field, W> getFieldWeights() {
            return WeightedBoomerang.this.getForwardFieldWeights();
          }

          @Override
          public void addCallRule(Rule<ControlFlowGraph.Edge, INode<Val>, W> rule) {
            if (preventCallRuleAdd(sourceQuery, rule)) {
              return;
            }
            super.addCallRule(rule);
          }

          @Override
          protected boolean forceUnbalanced(INode<Val> node, Collection<INode<Val>> sources) {
            return queryGraph.isRoot(sourceQuery);
          }

          @Override
          protected void overwriteFieldAtStatement(
              Edge fieldWriteStatement,
              Transition<Field, INode<Node<Edge, Val>>> killedTransition) {
            BackwardQuery backwardQuery =
                BackwardQuery.make(
                    killedTransition.getTarget().fact().stmt(),
                    fieldWriteStatement.getTarget().getRightOp());
            CopyAccessPathChain<W> copyAccessPathChain =
                new CopyAccessPathChain<>(
                    queryToSolvers.get(sourceQuery),
                    queryToBackwardSolvers.getOrCreate(backwardQuery),
                    fieldWriteStatement,
                    killedTransition);
            copyAccessPathChain.exec();
            queryGraph.addEdge(sourceQuery, killedTransition.getStart().fact(), backwardQuery);
          }

          @Override
          protected boolean preventCallTransitionAdd(
              Transition<ControlFlowGraph.Edge, INode<Val>> t, W weight) {
            checkTimeout();
            return super.preventCallTransitionAdd(t, weight);
          }

          @Override
          protected boolean preventFieldTransitionAdd(
              Transition<Field, INode<Node<ControlFlowGraph.Edge, Val>>> t, W weight) {
            checkTimeout();
            return super.preventFieldTransitionAdd(t, weight);
          }
        };

    solver.registerListener(
        node -> {
          if (node.stmt().getStart().isFieldStore()) {
            forwardHandleFieldWrite(node, createFieldStore(node.stmt()), sourceQuery);
          } else if (options.getArrayStrategy() != Strategies.ArrayStrategy.DISABLED
              && node.stmt().getStart().isArrayStore()) {
            forwardHandleFieldWrite(node, createArrayFieldStore(node.stmt()), sourceQuery);
          }

          addVisitedMethod(node.stmt().getStart().getMethod());

          if (options.handleMaps()) {
            handleMapsForward(solver, node);
          }
        });

    return solver;
  }

  private NestedWeightedPAutomatons<ControlFlowGraph.Edge, INode<Val>, W> createCallSummaries(
      final ForwardQuery sourceQuery,
      final NestedWeightedPAutomatons<ControlFlowGraph.Edge, INode<Val>, W> summaries) {
    return new NestedWeightedPAutomatons<>() {

      @Override
      public void putSummaryAutomaton(
          INode<Val> target, WeightedPAutomaton<ControlFlowGraph.Edge, INode<Val>, W> aut) {
        summaries.putSummaryAutomaton(target, aut);
      }

      @Override
      public WeightedPAutomaton<ControlFlowGraph.Edge, INode<Val>, W> getSummaryAutomaton(
          INode<Val> target) {
        AllocVal allocVal = sourceQuery.getAllocVal();
        Val f;
        if (target.fact().isUnbalanced()) {
          f = target.fact().asUnbalanced(null);
        } else {
          f = target.fact();
        }
        if (f.equals(allocVal.getDelegate())) {
          return queryToSolvers.getOrCreate(sourceQuery).getCallAutomaton();
        }

        return summaries.getSummaryAutomaton(target);
      }
    };
  }

  private NestedWeightedPAutomatons<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W>
      createFieldSummaries(
          final ForwardQuery sourceQuery,
          final NestedWeightedPAutomatons<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W>
              summaries) {
    return new NestedWeightedPAutomatons<>() {

      @Override
      public void putSummaryAutomaton(
          INode<Node<ControlFlowGraph.Edge, Val>> target,
          WeightedPAutomaton<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W> aut) {
        summaries.putSummaryAutomaton(target, aut);
      }

      @Override
      public WeightedPAutomaton<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W>
          getSummaryAutomaton(INode<Node<ControlFlowGraph.Edge, Val>> target) {
        if (sourceQuery != null) {
          ForwardBoomerangSolver<W> solver = queryToSolvers.getOrCreate(sourceQuery);
          // The states a query starts from are shared by all queries of the same allocation
          if (target.fact().equals(sourceQuery.asNode())
              || target.equals(solver.createQueryNodeField(sourceQuery))) {
            return solver.getFieldAutomaton();
          }
        }
        return summaries.getSummaryAutomaton(target);
      }
    };
  }

  public boolean preventCallRuleAdd(
      ForwardQuery sourceQuery, Rule<ControlFlowGraph.Edge, INode<Val>, W> rule) {
    return false;
  }

  protected FieldWritePOI createArrayFieldStore(Edge s) {
    IArrayRef base = s.getStart().getArrayBase();
    return fieldWrites.getOrCreate(
        new FieldWritePOI(
            s, base.getBase(), ArrayField.getInstance(base.getIndex()), s.getStart().getRightOp()));
  }

  protected FieldWritePOI createFieldStore(Edge cfgEdge) {
    Statement s = cfgEdge.getStart();

    IInstanceFieldRef fieldRef = s.getFieldStore();
    Val storedVal = s.getRightOp();

    return fieldWrites.getOrCreate(
        new FieldWritePOI(cfgEdge, fieldRef.getBase(), fieldRef.getField(), storedVal));
  }

  protected void forwardHandleFieldWrite(
      final Node<ControlFlowGraph.Edge, Val> node,
      final FieldWritePOI fieldWritePoi,
      final ForwardQuery sourceQuery) {
    BackwardQuery backwardQuery = BackwardQuery.make(node.stmt(), fieldWritePoi.getBaseVar());
    if (node.fact().equals(fieldWritePoi.getStoredVar())) {
      backwardSolve(backwardQuery);
      queryGraph.addEdge(sourceQuery, node, backwardQuery);
      queryToSolvers
          .get(sourceQuery)
          .registerStatementFieldTransitionListener(
              new ForwardHandleFieldWrite(sourceQuery, fieldWritePoi, node.stmt()));
    }
    if (node.fact().equals(fieldWritePoi.getBaseVar())) {
      queryToSolvers
          .getOrCreate(sourceQuery)
          .getFieldAutomaton()
          .registerListener(
              new TriggerBaseAllocationAtFieldWrite(
                  new SingleNode<>(node), fieldWritePoi, sourceQuery));
    }
  }

  public void unregisterAllListeners() {
    for (AbstractBoomerangSolver<W> solver : queryToSolvers.values()) {
      solver.unregisterAllListeners();
    }
    for (AbstractBoomerangSolver<W> solver : queryToBackwardSolvers.values()) {
      solver.unregisterAllListeners();
    }
    this.cfg.unregisterAllListeners();
    this.queryGraph.unregisterAllListeners();
    this.poiListeners.clear();
    this.activatedPoi.clear();
    this.fieldWrites.clear();
  }

  public DefaultValueMap<BackwardQuery, BackwardBoomerangSolver<W>> getBackwardSolvers() {
    return queryToBackwardSolvers;
  }

  public QueryGraph<W> getQueryGraph() {
    return queryGraph;
  }

  /**
   * The backward query reached the allocation of an object whose field it reads. The field's value
   * may be written after the allocation, through an alias of the object. The forward query of the
   * object finds the aliases; at each of their stores to the field, the backward query continues
   * with the access path it had at the allocation.
   */
  private void continueAtAliasedFieldStores(
      Node<ControlFlowGraph.Edge, Val> allocNode, ForwardQuery forwardQuery, Field field) {
    queryToSolvers
        .getOrCreate(forwardQuery)
        .getFieldAutomaton()
        .registerListener(
            (WPAUpdateListener<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W>)
                (aliasTrans, weight, aut) -> {
                  if (aliasTrans.getStart() instanceof GeneratedState
                      || !aliasTrans.getLabel().equals(EmptyField.getInstance())) {
                    return;
                  }
                  Node<ControlFlowGraph.Edge, Val> alias = aliasTrans.getStart().fact();
                  Statement stmt = alias.stmt().getStart();
                  boolean storesField =
                      field instanceof ArrayField
                          ? stmt.isArrayStore()
                              && stmt.getArrayBase().getBase().equals(alias.fact())
                          : stmt.isFieldStore()
                              && stmt.getFieldStore().getBase().equals(alias.fact())
                              && stmt.getFieldStore().getField().equals(field);
                  if (storesField) {
                    backwardSolverIns.addNormalFieldFlow(allocNode, alias);
                    backwardSolverIns.addNormalCallFlow(allocNode, alias);
                  }
                });
  }

  /**
   * Waits for a field to follow an array index on the access path of a backward query, as in
   * a.[i].f, and then finds the aliases of the array that store elements to it.
   */
  private final class ArrayElementFieldListener
      extends WPAStateListener<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W> {

    private final ArrayField arrayField;
    private final AllocVal val;
    private final BackwardQuery key;
    private final Node<ControlFlowGraph.Edge, Val> node;

    ArrayElementFieldListener(
        INode<Node<ControlFlowGraph.Edge, Val>> state,
        ArrayField arrayField,
        AllocVal val,
        BackwardQuery key,
        Node<ControlFlowGraph.Edge, Val> node) {
      super(state);
      this.arrayField = arrayField;
      this.val = val;
      this.key = key;
      this.node = node;
    }

    @Override
    public void onOutTransitionAdded(
        Transition<Field, INode<Node<ControlFlowGraph.Edge, Val>>> t,
        W w,
        WeightedPAutomaton<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W> aut) {
      if (t.getLabel().equals(EmptyField.getInstance())
          || t.getLabel().equals(EpsilonField.getInstance())
          || t.getLabel() instanceof ArrayField) {
        return;
      }
      ForwardQuery arrayQuery = new ForwardQuery(node.stmt(), val);
      forwardSolve(arrayQuery);
      queryGraph.addEdge(key, node, arrayQuery);
      continueAtAliasedFieldStores(node, arrayQuery, arrayField);
    }

    @Override
    public void onInTransitionAdded(
        Transition<Field, INode<Node<ControlFlowGraph.Edge, Val>>> t,
        W w,
        WeightedPAutomaton<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W> aut) {}

    @Override
    public boolean equals(Object o) {
      if (!super.equals(o)) return false;
      ArrayElementFieldListener other = (ArrayElementFieldListener) o;
      return arrayField.equals(other.arrayField)
          && val.equals(other.val)
          && key.equals(other.key)
          && node.equals(other.node);
    }

    @Override
    public int hashCode() {
      return Objects.hash(super.hashCode(), arrayField, val, key, node);
    }
  }

  /**
   * Whether the allocation {@code val} may hold array elements {@code depth} dimensions deep. The
   * backward flow ignores types, so its field stack may index into an allocation that is no array,
   * like {@code null} or {@code new A()}, or index deeper than the array has dimensions. The forward
   * queries for such elements cannot find anything but cost as much as the allocation's own query.
   */
  private static boolean canHoldArrayElements(AllocVal val, int depth) {
    Val allocation = val.getAllocVal();
    Type type;
    if (allocation.isArrayAllocationVal()) {
      type = allocation.getType();
    } else if (allocation.isNewExpr() || allocation.isNull() || allocation.isConstant()) {
      return false;
    } else {
      // An allocation site of a custom IAllocationSite, typed by the local it is assigned to
      type = val.getType();
    }
    for (int i = 0; i < depth; i++) {
      if (!type.isArrayType()) {
        // Only these types can be arrays, too
        String name = type.toString();
        return name.equals("java.lang.Object")
            || name.equals("java.lang.Cloneable")
            || name.equals("java.io.Serializable");
      }
      type = type.getArrayBaseType();
    }
    return true;
  }

  private final class EmptyFieldListener
      extends WPAStateListener<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W> {

    private final BackwardQuery key;
    private final Node<ControlFlowGraph.Edge, Val> node;

    public EmptyFieldListener(BackwardQuery key, Node<ControlFlowGraph.Edge, Val> node) {
      super(new SingleNode<>(node));
      this.key = key;
      this.node = node;
    }

    @Override
    public int hashCode() {
      final int prime = 31;
      int result = super.hashCode();
      result = prime * result + getEnclosingInstance().hashCode();
      return result;
    }

    @Override
    public boolean equals(Object obj) {
      if (this == obj) return true;
      if (!super.equals(obj)) return false;
      if (getClass() != obj.getClass()) return false;
      EmptyFieldListener other = (EmptyFieldListener) obj;
      return getEnclosingInstance().equals(other.getEnclosingInstance());
    }

    @Override
    public void onOutTransitionAdded(
        Transition<Field, INode<Node<ControlFlowGraph.Edge, Val>>> t,
        W w,
        WeightedPAutomaton<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W> weightedPAutomaton) {
      if (t.getLabel().equals(EpsilonField.getInstance())) return;
      Optional<AllocVal> allocNode = isAllocationNode(node.stmt(), node.fact());
      if (allocNode.isPresent()) {
        AllocVal val = allocNode.get();
        ForwardQuery forwardQuery;
        if (t.getLabel() instanceof ArrayField) {
          if (!canHoldArrayElements(val, 1)) {
            // The backward flow ignores types, so it may reach an allocation that is no array
            return;
          }
          // An array element whose field the query reads, as in a.[i].f
          WeightedBoomerang.this
              .backwardSolverIns
              .getFieldAutomaton()
              .registerListener(
                  new ArrayElementFieldListener(
                      t.getTarget(), (ArrayField) t.getLabel(), val, key, node));
          WeightedBoomerang.this
              .backwardSolverIns
              .getFieldAutomaton()
              .registerListener(
                  new ArrayAllocationListener(
                      List.of(((ArrayField) t.getLabel()).getIndex()),
                      Set.of(t.getStart(), t.getTarget()),
                      t.getTarget(),
                      val,
                      key,
                      node));
        } else {
          forwardQuery = new ForwardQuery(node.stmt(), val);
          forwardSolve(forwardQuery);
          queryGraph.addEdge(key, node, forwardQuery);
          if (!t.getLabel().equals(EmptyField.getInstance())) {
            continueAtAliasedFieldStores(node, forwardQuery, t.getLabel());
          }
        }
      }
    }

    @Override
    public void onInTransitionAdded(
        Transition<Field, INode<Node<ControlFlowGraph.Edge, Val>>> t,
        W w,
        WeightedPAutomaton<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W> weightedPAutomaton) {}

    private WeightedBoomerang getEnclosingInstance() {
      return WeightedBoomerang.this;
    }
  }

  /**
   * Collects the array indices on the field stack of an array allocation. The indices start the
   * forward queries for the array's elements, which may lie in sub-arrays of a multi-dimensional
   * array allocation.
   */
  private final class ArrayAllocationListener
      extends WPAStateListener<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W> {

    private final List<Integer> indices;
    private final Set<INode<Node<ControlFlowGraph.Edge, Val>>> visitedStates;
    private final AllocVal val;
    private final BackwardQuery key;
    private final Node<ControlFlowGraph.Edge, Val> node;

    public ArrayAllocationListener(
        List<Integer> indices,
        Set<INode<Node<ControlFlowGraph.Edge, Val>>> visitedStates,
        INode<Node<ControlFlowGraph.Edge, Val>> target,
        AllocVal val,
        BackwardQuery key,
        Node<ControlFlowGraph.Edge, Val> node) {
      super(target);
      this.indices = indices;
      this.visitedStates = visitedStates;
      this.val = val;
      this.key = key;
      this.node = node;
    }

    @Override
    public void onOutTransitionAdded(
        Transition<Field, INode<Node<ControlFlowGraph.Edge, Val>>> t,
        W w,
        WeightedPAutomaton<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W> weightedPAutomaton) {
      if (t.getLabel().equals(EmptyField.getInstance()) && indices.size() == 1) {
        ForwardQueryArray forwardQuery = new ForwardQueryArray(node.stmt(), val, indices.get(0));
        forwardSolve(forwardQuery);
        queryGraph.addEdge(key, node, forwardQuery);
      }
      if (t.getLabel() instanceof ArrayField) {
        List<Integer> extendedIndices = new ArrayList<>(indices);
        extendedIndices.add(((ArrayField) t.getLabel()).getIndex());
        if (!canHoldArrayElements(val, extendedIndices.size())) {
          return;
        }

        ForwardQueryMultiDimensionalArray forwardQuery =
            new ForwardQueryMultiDimensionalArray(node.stmt(), val, extendedIndices);
        forwardSolve(forwardQuery);
        queryGraph.addEdge(key, node, forwardQuery);

        // Deeper dimensions; stop at cycles in the field automaton
        if (!visitedStates.contains(t.getTarget())) {
          Set<INode<Node<ControlFlowGraph.Edge, Val>>> extendedVisitedStates =
              new HashSet<>(visitedStates);
          extendedVisitedStates.add(t.getTarget());
          weightedPAutomaton.registerListener(
              new ArrayAllocationListener(
                  List.copyOf(extendedIndices),
                  Set.copyOf(extendedVisitedStates),
                  t.getTarget(),
                  val,
                  key,
                  node));
        }
      }
    }

    @Override
    public void onInTransitionAdded(
        Transition<Field, INode<Node<ControlFlowGraph.Edge, Val>>> t,
        W w,
        WeightedPAutomaton<Field, INode<Node<ControlFlowGraph.Edge, Val>>, W> weightedPAutomaton) {}

    private WeightedBoomerang getEnclosingInstance() {
      return WeightedBoomerang.this;
    }

    @Override
    public int hashCode() {
      return java.util.Objects.hash(
          super.hashCode(), getEnclosingInstance(), indices, visitedStates, val, key, node);
    }

    @Override
    public boolean equals(Object obj) {
      if (this == obj) return true;
      if (!super.equals(obj)) return false;
      if (getClass() != obj.getClass()) return false;
      ArrayAllocationListener other = (ArrayAllocationListener) obj;
      return getEnclosingInstance().equals(other.getEnclosingInstance())
          && indices.equals(other.indices)
          && visitedStates.equals(other.visitedStates)
          && val.equals(other.val)
          && key.equals(other.key)
          && node.equals(other.node);
    }
  }

  private final class ForwardHandleFieldWrite
      extends ControlFlowEdgeBasedFieldTransitionListener<W> {
    private final Query sourceQuery;
    private final AbstractPOI<Edge, Val, Field> fieldWritePoi;
    private final ControlFlowGraph.Edge stmt;

    private ForwardHandleFieldWrite(
        Query sourceQuery,
        AbstractPOI<Edge, Val, Field> fieldWritePoi,
        ControlFlowGraph.Edge statement) {
      super(statement);
      this.sourceQuery = sourceQuery;
      this.fieldWritePoi = fieldWritePoi;
      this.stmt = statement;
    }

    @Override
    public void onAddedTransition(Transition<Field, INode<Node<ControlFlowGraph.Edge, Val>>> t) {
      if (t.getStart() instanceof GeneratedState) return;
      if (t.getStart().fact().stmt().equals(stmt)) {
        fieldWritePoi.addFlowAllocation(sourceQuery);
      }
    }

    @Override
    public int hashCode() {
      final int prime = 31;
      int result = 1;
      result = prime * result + getOuterType().hashCode();
      result = prime * result + ((sourceQuery == null) ? 0 : sourceQuery.hashCode());
      return result;
    }

    @Override
    public boolean equals(Object obj) {
      if (this == obj) return true;
      if (obj == null) return false;
      if (getClass() != obj.getClass()) return false;
      ForwardHandleFieldWrite other = (ForwardHandleFieldWrite) obj;
      if (!getOuterType().equals(other.getOuterType())) return false;
      if (sourceQuery == null) {
        return other.sourceQuery == null;
      } else return sourceQuery.equals(other.sourceQuery);
    }

    private WeightedBoomerang getOuterType() {
      return WeightedBoomerang.this;
    }
  }

  private class TriggerBaseAllocationAtFieldWrite
      extends WPAStateListener<Field, INode<Node<Edge, Val>>, W> {

    private final PointOfIndirection<Edge, Val, Field> fieldWritePoi;
    private final ForwardQuery sourceQuery;

    public TriggerBaseAllocationAtFieldWrite(
        INode<Node<Edge, Val>> state,
        PointOfIndirection<Edge, Val, Field> fieldWritePoi,
        ForwardQuery sourceQuery) {
      super(state);
      this.fieldWritePoi = fieldWritePoi;
      this.sourceQuery = sourceQuery;
    }

    @Override
    public void onOutTransitionAdded(
        Transition<Field, INode<Node<Edge, Val>>> t,
        W w,
        WeightedPAutomaton<Field, INode<Node<Edge, Val>>, W> aut) {
      if (isAllocationNode(t.getTarget().fact().fact(), sourceQuery)) {
        fieldWritePoi.addBaseAllocation(sourceQuery);
      }
    }

    @Override
    public void onInTransitionAdded(
        Transition<Field, INode<Node<Edge, Val>>> t,
        W w,
        WeightedPAutomaton<Field, INode<Node<Edge, Val>>, W> aut) {}

    @Override
    public int hashCode() {
      final int prime = 31;
      int result = super.hashCode();
      result = prime * result + getOuterType().hashCode();
      result = prime * result + ((fieldWritePoi == null) ? 0 : fieldWritePoi.hashCode());
      result = prime * result + ((sourceQuery == null) ? 0 : sourceQuery.hashCode());
      return result;
    }

    @Override
    public boolean equals(Object obj) {
      if (this == obj) return true;
      if (!super.equals(obj)) return false;
      if (getClass() != obj.getClass()) return false;
      TriggerBaseAllocationAtFieldWrite other = (TriggerBaseAllocationAtFieldWrite) obj;
      if (!getOuterType().equals(other.getOuterType())) return false;
      if (fieldWritePoi == null) {
        if (other.fieldWritePoi != null) return false;
      } else if (!fieldWritePoi.equals(other.fieldWritePoi)) return false;
      if (sourceQuery == null) {
        return other.sourceQuery == null;
      } else return sourceQuery.equals(other.sourceQuery);
    }

    private WeightedBoomerang getOuterType() {
      return WeightedBoomerang.this;
    }
  }

  private boolean isAllocationNode(Val fact, ForwardQuery sourceQuery) {
    /*TODO Replace by new designated type: see AbstractBoomerangSolver*/
    return fact.equals(sourceQuery.var().asUnbalanced(sourceQuery.cfgEdge()));
  }

  private ObservableICFG<Statement, Method> bwicfg() {
    if (bwicfg == null) bwicfg = new BackwardsObservableICFG(icfg());
    return bwicfg;
  }

  public ForwardBoomerangResults<W> solve(ForwardQuery query) {
    if (!options.allowMultipleQueries() && solving) {
      throw new RuntimeException(
          "One cannot re-use the same Boomerang solver for more than one query, unless option allowMultipleQueries is enabled. If allowMultipleQueries is enabled, ensure to call unregisterAllListeners() on this instance upon termination of all queries.");
    }
    solving = true;
    if (!analysisWatch.isRunning()) {
      analysisWatch.start();
    }
    boolean timedout = false;
    try {
      queryGraph.addRoot(query);
      contextFreeMethods.add(query.cfgEdge().getMethod());
      LOGGER.trace("Starting forward analysis of: {}", query);
      forwardSolve(query);
      LOGGER.trace(
          "Query terminated in {} ({}), visited methods {}",
          analysisWatch,
          query,
          visitedMethods.size());
      LOGGER.trace("Query Graph \n{}", queryGraph.toDotString());
      icfg.computeFallback();
    } catch (BoomerangTimeoutException e) {
      timedout = true;
      LOGGER.trace(
          "Timeout ({}) of query: {}, visited methods {}",
          analysisWatch,
          query,
          visitedMethods.size());
    } catch (Throwable e) {
      LOGGER.error("Solving query crashed", e);
    }
    if (!options.allowMultipleQueries()) {
      unregisterAllListeners();
    }

    if (analysisWatch.isRunning()) {
      analysisWatch.stop();
    }
    ForwardBoomerangResults<W> forwardResults =
        new ForwardBoomerangResults<>(
            query,
            icfg(),
            cfg(),
            timedout,
            this.queryToSolvers,
            getStats(),
            analysisWatch,
            visitedMethods);
    // Only the top-level query releases: solveUnderScope(..) runs nested inside an outer analysis
    // that still needs these solvers.
    if (options.releaseSolversAfterQuery()) {
      forwardResults.releaseSolvers();
    }
    return forwardResults;
  }

  public BackwardBoomerangResults<W> solve(BackwardQuery query) {
    return solve(query, true, true);
  }

  public BackwardBoomerangResults<W> solve(BackwardQuery query, boolean timing) {
    return solve(query, timing, true);
  }

  public BackwardBoomerangResults<W> solve(BackwardQuery query, boolean timing, boolean fallback) {
    if (!options.allowMultipleQueries() && solving) {
      throw new RuntimeException(
          "One cannot re-use the same Boomerang solver for more than one query, unless option allowMultipleQueries is enabled. If allowMultipleQueries is enabled, ensure to call unregisterAllListeners() on this instance upon termination of all queries.");
    }
    solving = true;
    if (timing && !analysisWatch.isRunning()) {
      analysisWatch.start();
    }
    boolean timedout = false;
    try {
      queryGraph.addRoot(query);
      LOGGER.trace("Starting backward analysis of: {}", query);
      backwardSolve(query);
      if (fallback) {
        icfg.computeFallback();
      }
    } catch (BoomerangTimeoutException e) {
      timedout = true;
      LOGGER.trace("Timeout ({}) of query: {} ", analysisWatch, query);
    }
    debugOutput();
    // printAllBackwardCallAutomatonFlow();
    if (!options.allowMultipleQueries()) {
      unregisterAllListeners();
    }
    if (timing && analysisWatch.isRunning()) {
      analysisWatch.stop();
    }
    return new BackwardBoomerangResults<>(
        query, timedout, this.queryToSolvers, backwardSolverIns, getStats(), analysisWatch);
  }

  public BackwardBoomerangResults<W> solveUnderScope(
      BackwardQuery query, Node<Edge, Val> triggeringNode, Query parentQuery) {
    if (!options.allowMultipleQueries() && solving) {
      throw new RuntimeException(
          "One cannot re-use the same Boomerang solver for more than one query, unless option allowMultipleQueries is enabled. If allowMultipleQueries is enabled, ensure to call unregisterAllListeners() on this instance upon termination of all queries.");
    }
    solving = true;
    if (!analysisWatch.isRunning()) {
      analysisWatch.start();
    }
    boolean timedout = false;
    try {

      LOGGER.trace("Starting backward analysis of: {}", query);
      backwardSolve(query);
      queryGraph.addEdge(parentQuery, triggeringNode, query);
      icfg.computeFallback();
      this.debugOutput();
    } catch (BoomerangTimeoutException e) {
      timedout = true;
      LOGGER.trace("Timeout ({}) of query: {} ", analysisWatch, query);
    }
    if (analysisWatch.isRunning()) {
      analysisWatch.stop();
    }
    return new BackwardBoomerangResults<>(
        query, timedout, this.queryToSolvers, backwardSolverIns, getStats(), analysisWatch);
  }

  public ForwardBoomerangResults<W> solveUnderScope(
      ForwardQuery query, Node<Edge, Val> triggeringNode, Query parentQuery) {
    if (!options.allowMultipleQueries() && solving) {
      throw new RuntimeException(
          "One cannot re-use the same Boomerang solver for more than one query, unless option allowMultipleQueries is enabled. If allowMultipleQueries is enabled, ensure to call unregisterAllListeners() on this instance upon termination of all queries.");
    }
    solving = true;
    if (!analysisWatch.isRunning()) {
      analysisWatch.start();
    }
    boolean timedout = false;
    try {
      LOGGER.trace("Starting forward analysis of: {}", query);
      forwardSolve(query);
      queryGraph.addEdge(parentQuery, triggeringNode, query);
      icfg.computeFallback();
      LOGGER.trace(
          "Query terminated in {} ({}), visited methods {}",
          analysisWatch,
          query,
          visitedMethods.size());
    } catch (BoomerangTimeoutException e) {
      timedout = true;
      LOGGER.trace(
          "Timeout ({}) of query: {}, visited methods {}",
          analysisWatch,
          query,
          visitedMethods.size());
    } catch (Throwable e) {
      LOGGER.error("Solving query crashed", e);
    }
    if (!options.allowMultipleQueries()) {
      unregisterAllListeners();
    }

    if (analysisWatch.isRunning()) {
      analysisWatch.stop();
    }
    return new ForwardBoomerangResults<>(
        query,
        icfg(),
        cfg(),
        timedout,
        this.queryToSolvers,
        getStats(),
        analysisWatch,
        visitedMethods);
  }

  public void debugOutput() {
    if (LOGGER.isTraceEnabled()) {
      LOGGER.trace("Query Graph \n{}", queryGraph.toDotString());
      // LOGGER.trace("Terminated backward analysis of: {}", query);
      LOGGER.trace("#ForwardSolvers: {}", queryToSolvers.size());
      printAllAutomata();
      printAllForwardCallAutomatonFlow();
      printAllBackwardCallAutomatonFlow();
    }
  }

  protected void backwardSolve(BackwardQuery query) {
    AbstractBoomerangSolver<W> solver = queryToBackwardSolvers.getOrCreate(query);
    INode<Node<ControlFlowGraph.Edge, Val>> fieldTarget = solver.createQueryNodeField(query);
    INode<Val> callTarget =
        solver.generateCallState(new SingleNode<>(query.var()), query.cfgEdge());
    Method method = query.cfgEdge().getMethod();
    if (rootQueries.isEmpty()) {
      contextFreeMethods.add(method);
      rootQueries.add(callTarget);
    } else if (queryGraph.isRoot(query) && contextFreeMethods.contains(method)) {
      rootQueries.add(callTarget);
    }
    solver.solve(
        query.asNode(), EmptyField.getInstance(), fieldTarget, query.cfgEdge(), callTarget);
  }

  private AbstractBoomerangSolver<W> forwardSolve(ForwardQuery query) {
    ControlFlowGraph.Edge cfgEdge = query.asNode().stmt();
    AbstractBoomerangSolver<W> solver = queryToSolvers.getOrCreate(query);
    INode<Node<ControlFlowGraph.Edge, Val>> fieldTarget = solver.createQueryNodeField(query);
    INode<Val> callTarget =
        solver.generateCallState(new SingleNode<>(query.var()), query.cfgEdge());
    Statement stmt = cfgEdge.getStart();
    if (!(stmt.isFieldStore())
        && query instanceof ForwardQueryArray
        && options.getArrayStrategy() != Strategies.ArrayStrategy.DISABLED) {
      if (query instanceof ForwardQueryMultiDimensionalArray) {
        ForwardQueryMultiDimensionalArray arrayQuery = ((ForwardQueryMultiDimensionalArray) query);
        Node<ControlFlowGraph.Edge, Val> node =
            new Node<>(query.cfgEdge(), query.getAllocVal().getDelegate());
        SingleNode<Node<ControlFlowGraph.Edge, Val>> sourceVal = new SingleNode<>(node);
        INode<Node<ControlFlowGraph.Edge, Val>> current = sourceVal;
        for (Integer index : arrayQuery.getIndices()) {
          ArrayField arrayField = ArrayField.getInstance(index);
          // Generate the states from the previous state, so that repeated indices get distinct
          // states
          INode<Node<ControlFlowGraph.Edge, Val>> genState =
              solver.generateFieldState(current, arrayField);
          insertTransition(solver, new Transition<>(current, arrayField, genState));
          current = genState;
        }
        insertTransition(solver, new Transition<>(current, EmptyField.getInstance(), fieldTarget));
      } else {
        ForwardQueryArray arrayQuery = ((ForwardQueryArray) query);
        Node<ControlFlowGraph.Edge, Val> node =
            new Node<>(query.cfgEdge(), query.getAllocVal().getDelegate());
        SingleNode<Node<ControlFlowGraph.Edge, Val>> sourceVal = new SingleNode<>(node);
        INode<Node<ControlFlowGraph.Edge, Val>> genState =
            solver.generateFieldState(sourceVal, ArrayField.getInstance(arrayQuery.getIndex()));
        insertTransition(
            solver,
            new Transition<>(sourceVal, ArrayField.getInstance(arrayQuery.getIndex()), genState));
        insertTransition(
            solver,
            new Transition<>(genState, EmptyField.getInstance(), fieldTarget));
      }
    }
    Val var;
    Field field;
    if (stmt.isFieldStore()) {
      IInstanceFieldRef fieldRef = stmt.getFieldStore();

      var = fieldRef.getBase();
      field = fieldRef.getField();
      forwardHandleFieldWrite(
          new Node<>(cfgEdge, stmt.getRightOp()),
          new FieldWritePOI(cfgEdge, var, field, stmt.getRightOp()),
          query);
    } else {
      var = query.getAllocVal().getDelegate();
      field = EmptyField.getInstance();
    }
    if (query instanceof WeightedForwardQuery) {
      WeightedForwardQuery<W> q = (WeightedForwardQuery<W>) query;
      // Convert AllocVal -> Val
      solver.solve(new Node<>(cfgEdge, var), field, fieldTarget, cfgEdge, callTarget, q.weight());
    } else {
      // Convert AllocVal -> Val
      solver.solve(new Node<>(cfgEdge, var), field, fieldTarget, cfgEdge, callTarget);
    }

    return solver;
  }

  private boolean insertTransition(
      AbstractBoomerangSolver<W> solver,
      Transition<Field, INode<Node<ControlFlowGraph.Edge, Val>>> transition) {
    return solver.addFieldTransition(transition);
  }

  public class FieldWritePOI extends AbstractPOI<Edge, Val, Field> {

    public FieldWritePOI(Edge statement, Val base, Field field, Val stored) {
      super(statement, base, field, stored);
    }

    @Override
    public void execute(final ForwardQuery baseAllocation, final Query flowAllocation) {
      if (flowAllocation instanceof BackwardQuery) {
      } else if (flowAllocation instanceof ForwardQuery) {
        ForwardBoomerangSolver<W> baseSolver = queryToSolvers.get(baseAllocation);
        ForwardBoomerangSolver<W> flowSolver = queryToSolvers.get(flowAllocation);
        // The base and the stored value only meet at the store in a common calling context
        new CommonCallingContext<>(
                baseSolver,
                getBaseVar(),
                flowSolver,
                getStoredVar(),
                getCfgEdge(),
                () -> {
                  ExecuteImportFieldStmtPOI<W> exec =
                      new ExecuteImportFieldStmtPOI<>(baseSolver, flowSolver, FieldWritePOI.this) {
                        public void activate(INode<Node<Edge, Val>> start) {
                          activateAllPois(new SolverPair(flowSolver, baseSolver), start);
                        }
                      };
                  registerActivationListener(new SolverPair(flowSolver, baseSolver), exec);
                  exec.solve();
                })
            .start();
      }
    }
  }

  protected void activateAllPois(SolverPair pair, INode<Node<Edge, Val>> start) {
    if (activatedPoi.put(pair, start)) {
      Collection<ExecuteImportFieldStmtPOI<W>> listeners = poiListeners.get(pair);
      for (ExecuteImportFieldStmtPOI<W> l : Lists.newArrayList(listeners)) {
        l.trigger(start);
      }
    }
  }

  public void registerActivationListener(SolverPair solverPair, ExecuteImportFieldStmtPOI<W> exec) {
    Collection<INode<Node<Edge, Val>>> listeners = activatedPoi.get(solverPair);
    for (INode<Node<Edge, Val>> node : Lists.newArrayList(listeners)) {
      exec.trigger(node);
    }
    poiListeners.put(solverPair, exec);
  }

  private class SolverPair {

    private final AbstractBoomerangSolver<W> flowSolver;
    private final AbstractBoomerangSolver<W> baseSolver;

    public SolverPair(
        AbstractBoomerangSolver<W> flowSolver, AbstractBoomerangSolver<W> baseSolver) {
      this.flowSolver = flowSolver;
      this.baseSolver = baseSolver;
    }

    @Override
    public int hashCode() {
      final int prime = 31;
      int result = 1;
      result = prime * result + getOuterType().hashCode();
      result = prime * result + ((baseSolver == null) ? 0 : baseSolver.hashCode());
      result = prime * result + ((flowSolver == null) ? 0 : flowSolver.hashCode());
      return result;
    }

    @Override
    public boolean equals(Object obj) {
      if (this == obj) return true;
      if (obj == null) return false;
      if (getClass() != obj.getClass()) return false;
      SolverPair other = (SolverPair) obj;
      if (!getOuterType().equals(other.getOuterType())) return false;
      if (baseSolver == null) {
        if (other.baseSolver != null) return false;
      } else if (!baseSolver.equals(other.baseSolver)) return false;
      if (flowSolver == null) {
        return other.flowSolver == null;
      } else return flowSolver.equals(other.flowSolver);
    }

    private WeightedBoomerang getOuterType() {
      return WeightedBoomerang.this;
    }
  }

  public ObservableICFG<Statement, Method> icfg() {
    return icfg;
  }

  public ObservableControlFlowGraph cfg() {
    return cfg;
  }

  protected abstract WeightFunctions<ControlFlowGraph.Edge, Val, Field, W> getForwardFieldWeights();

  protected abstract WeightFunctions<ControlFlowGraph.Edge, Val, Field, W>
      getBackwardFieldWeights();

  protected abstract WeightFunctions<ControlFlowGraph.Edge, Val, ControlFlowGraph.Edge, W>
      getBackwardCallWeights();

  protected abstract WeightFunctions<ControlFlowGraph.Edge, Val, ControlFlowGraph.Edge, W>
      getForwardCallWeights(ForwardQuery sourceQuery);

  public DefaultValueMap<ForwardQuery, ForwardBoomerangSolver<W>> getSolvers() {
    return queryToSolvers;
  }

  public void debugOutput(Debugger<W> debugger) {
    debugger.done(icfg, cfg, visitedMethods, queryToSolvers);
  }

  public IBoomerangStats<W> getStats() {
    return stats;
  }

  public void onCreateSubSolver(Query key, AbstractBoomerangSolver<W> solver) {
    for (SolverCreationListener<W> l : solverCreationListeners) {
      l.onCreatedSolver(key, solver);
    }
  }

  public void registerSolverCreationListener(SolverCreationListener<W> l) {
    if (solverCreationListeners.add(l)) {
      for (Entry<ForwardQuery, ForwardBoomerangSolver<W>> e :
          Lists.newArrayList(queryToSolvers.entrySet())) {
        l.onCreatedSolver(e.getKey(), e.getValue());
      }
    }
  }

  public Table<ControlFlowGraph.Edge, Val, W> getResults(ForwardQuery seed) {
    final Table<ControlFlowGraph.Edge, Val, W> results = HashBasedTable.create();
    WeightedPAutomaton<ControlFlowGraph.Edge, INode<Val>, W> fieldAut =
        queryToSolvers.getOrCreate(seed).getCallAutomaton();
    for (Entry<Transition<ControlFlowGraph.Edge, INode<Val>>, W> e :
        fieldAut.getTransitionsToFinalWeights().entrySet()) {
      Transition<ControlFlowGraph.Edge, INode<Val>> t = e.getKey();
      W w = e.getValue();
      if (t.getLabel().equals(ControlFlowGraph.Edge.epsilon())) continue;
      if (t.getStart().fact().isLocal()
          && !t.getLabel().getStart().getMethod().equals(t.getStart().fact().m())) continue;
      results.put(t.getLabel(), t.getStart().fact(), w);
    }
    return results;
  }

  public BoomerangOptions getOptions() {
    return this.options;
  }

  public CallGraph getCallGraph() {
    return this.callGraph;
  }

  public Set<Method> getVisitedMethods() {
    return visitedMethods;
  }

  // For debugging purpose

  public void printCallAutomatonFlow(AbstractBoomerangSolver<W> solver) {
    final Table<ControlFlowGraph.Edge, Val, W> results = HashBasedTable.create();
    WeightedPAutomaton<ControlFlowGraph.Edge, INode<Val>, W> callAut = solver.getCallAutomaton();
    for (Entry<Transition<ControlFlowGraph.Edge, INode<Val>>, W> e :
        callAut.getTransitionsToFinalWeights().entrySet()) {
      Transition<ControlFlowGraph.Edge, INode<Val>> t = e.getKey();
      W w = e.getValue();
      if (t.getLabel().getStart().equals(EpsilonStatement.getInstance())) continue;
      if (t.getStart().fact().isLocal()
          && !t.getLabel().getStart().getMethod().equals(t.getStart().fact().m())) continue;
      results.put(t.getLabel(), t.getStart().fact(), w);
    }
    LOGGER.trace("Call Automaton flow for {}", solver);
    printResultsPerMethod(results);
  }

  private void printResultsPerMethod(Table<ControlFlowGraph.Edge, Val, W> results) {
    Multimap<Method, Cell<ControlFlowGraph.Edge, Val, W>> methodToRes = HashMultimap.create();
    for (Cell<ControlFlowGraph.Edge, Val, W> c : results.cellSet()) {
      methodToRes.put(c.getRowKey().getStart().getMethod(), c);
    }

    for (Method m : methodToRes.keySet()) {
      LOGGER.trace("Results in Method {}: ", m);
      for (Statement s : m.getStatements()) {
        LOGGER.trace("\tStatement {}: ", s);
        for (Cell<ControlFlowGraph.Edge, Val, W> c : methodToRes.get(m)) {
          if (c.getRowKey().getStart().equals(s)) {
            LOGGER.trace("\t\tVal: {}, W: {}", c.getColumnKey(), c.getValue() + " ");
          }
        }
      }
    }
  }

  public void printAllForwardCallAutomatonFlow() {
    for (Entry<ForwardQuery, ForwardBoomerangSolver<W>> e : queryToSolvers.entrySet()) {
      printCallAutomatonFlow(e.getValue());
    }
  }

  public void printAllBackwardCallAutomatonFlow() {
    for (Entry<BackwardQuery, BackwardBoomerangSolver<W>> e : queryToBackwardSolvers.entrySet()) {
      printCallAutomatonFlow(e.getValue());
    }
  }

  public void printAllAutomata() {
    for (Entry<ForwardQuery, ForwardBoomerangSolver<W>> e : queryToSolvers.entrySet()) {
      printAutomata(e.getKey());
    }

    LOGGER.trace("Backward Solver");

    for (Entry<BackwardQuery, BackwardBoomerangSolver<W>> e : queryToBackwardSolvers.entrySet()) {
      printAutomata(e.getKey());
    }
  }

  public void printAutomata(Query q) {
    if (LOGGER.isTraceEnabled() && q instanceof ForwardQuery) {
      LOGGER.trace("Solver {}", queryToSolvers.get(q).getQuery());
      LOGGER.trace("Field Automaton\n {}", queryToSolvers.get(q).getFieldAutomaton().toDotString());
      LOGGER.trace("Call Automaton\n {}", queryToSolvers.get(q).getCallAutomaton().toDotString());
    }
    if (LOGGER.isTraceEnabled() && q instanceof BackwardQuery) {
      LOGGER.trace("Solver {}", queryToBackwardSolvers.get(q));
      LOGGER.trace(
          "Field Automaton\n {}", queryToBackwardSolvers.get(q).getFieldAutomaton().toDotString());
      LOGGER.trace(
          "Call Automaton\n {}", queryToBackwardSolvers.get(q).getCallAutomaton().toDotString());
    }
  }

  private void printStats() {
    int forwardCallTransitions = 0;
    int backwardCallTransitions = 0;
    int forwardFieldTransitions = 0;
    int backwardFieldTransitions = 0;
    for (Entry<ForwardQuery, ForwardBoomerangSolver<W>> e : queryToSolvers.entrySet()) {
      if (e.getKey() != null) {
        forwardCallTransitions += e.getValue().getCallAutomaton().getTransitions().size();
        forwardFieldTransitions += e.getValue().getFieldAutomaton().getTransitions().size();
      } else {
        backwardCallTransitions += e.getValue().getCallAutomaton().getTransitions().size();
        backwardFieldTransitions += e.getValue().getFieldAutomaton().getTransitions().size();
      }
    }
    LOGGER.trace("Forward Call Transitions: {}", forwardCallTransitions);
    LOGGER.trace("Forward Field Transitions: {}", forwardFieldTransitions);

    LOGGER.trace("Backward Call Transitions: {}", backwardCallTransitions);
    LOGGER.trace("Backward Field Transitions: {}", backwardFieldTransitions);
  }

  private void printQueryTimes() {
    for (Entry<ForwardQuery, ForwardBoomerangSolver<W>> entry : queryToSolvers.entrySet()) {
      LOGGER.trace("{}", entry.getKey());
      LOGGER.trace("Call Automaton Time: {}", entry.getValue().getCallAutomaton().getWatch());
      LOGGER.trace("Field Automaton Time: {}", entry.getValue().getFieldAutomaton().getWatch());
    }
  }

  private void printElapsedTimes() {
    // LOGGER.debug("BackwardCallWatch " + backwardSolver.getCallAutomaton().getWatch());
    // LOGGER.debug("BackwardFieldWatch " + backwardSolver.getFieldAutomaton().getWatch());
    long forwardCallElaps = 0;
    long forwardFieldElaps = 0;
    for (ForwardBoomerangSolver<W> v : queryToSolvers.values()) {
      forwardCallElaps += v.getCallAutomaton().getWatch().elapsed(TimeUnit.SECONDS);
      forwardFieldElaps += v.getFieldAutomaton().getWatch().elapsed(TimeUnit.SECONDS);
    }

    LOGGER.trace("ForwardCallWatch " + forwardCallElaps + " s");
    LOGGER.trace("ForwardFieldWatch " + forwardFieldElaps + " s");
  }

  private void printRules() {
    // LOGGER.debug("BackwardCallRules " + backwardSolver.getCallPDS().getAllRules().size());
    // LOGGER.debug("BackwardFieldRules " + backwardSolver.getFieldPDS().getAllRules().size());
    long forwardCallElaps = 0;
    long forwardFieldElaps = 0;
    Set<Rule> allCallRules = new LinkedHashSet<>();
    Set<Rule> allFieldRules = new LinkedHashSet<>();
    for (ForwardBoomerangSolver<W> v : queryToSolvers.values()) {
      allCallRules.addAll(v.getCallPDS().getAllRules());
      allFieldRules.addAll(v.getFieldPDS().getAllRules());
      forwardCallElaps += v.getCallPDS().getAllRules().size();
      forwardFieldElaps += v.getFieldPDS().getAllRules().size();
    }

    LOGGER.trace("ForwardCallRules (total)" + forwardCallElaps);
    LOGGER.trace("ForwardFieldRules (total)" + forwardFieldElaps);

    LOGGER.trace("ForwardCallRules (deduplicated)" + allCallRules.size());
    LOGGER.trace("ForwardFieldRules (deduplicated)" + allFieldRules.size());
  }
}
