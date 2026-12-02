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
package boomerang.scope.sootup;

import java.util.*;
import java.util.stream.Collectors;
import org.jspecify.annotations.NonNull;
import sootup.core.graph.MutableControlFlowGraph;
import sootup.core.jimple.Jimple;
import sootup.core.jimple.basic.*;
import sootup.core.jimple.common.Immediate;
import sootup.core.jimple.common.LValue;
import sootup.core.jimple.common.Local;
import sootup.core.jimple.common.Value;
import sootup.core.jimple.common.constant.ClassConstant;
import sootup.core.jimple.common.constant.Constant;
import sootup.core.jimple.common.constant.NullConstant;
import sootup.core.jimple.common.expr.AbstractInstanceInvokeExpr;
import sootup.core.jimple.common.expr.AbstractInvokeExpr;
import sootup.core.jimple.common.expr.JCastExpr;
import sootup.core.jimple.common.expr.JDynamicInvokeExpr;
import sootup.core.jimple.common.expr.JStaticInvokeExpr;
import sootup.core.jimple.common.ref.JArrayRef;
import sootup.core.jimple.common.ref.JInstanceFieldRef;
import sootup.core.jimple.common.ref.JStaticFieldRef;
import sootup.core.jimple.common.stmt.*;
import sootup.core.model.Body;
import sootup.core.model.SootClass;
import sootup.core.model.SootField;
import sootup.core.signatures.FieldSignature;
import sootup.core.interceptor.BodyInterceptor;
import sootup.core.types.ClassType;
import sootup.core.types.ReferenceType;
import sootup.core.views.View;

public class BoomerangPreInterceptor implements BodyInterceptor {

  private final boolean transformConstantsSettings;

  private static final String CONSTRUCTOR = "<init>";
  private static final String LABEL = "varReplacer";
  private static final String ARTIFICIAL_CAST_LOCAL = "#";
  private int replaceCounter = 0;

  public BoomerangPreInterceptor() {
    this(true);
  }

  public BoomerangPreInterceptor(boolean transformConstantsSettings) {
    this.transformConstantsSettings = transformConstantsSettings;
  }

  @Override
  public void interceptBody(Body.@NonNull BodyBuilder bodyBuilder, @NonNull View view) {
    inlineArtificialCasts(bodyBuilder);
    addNopStatementsToMethod(bodyBuilder);

    if (bodyBuilder.getMethodSignature().getName().equals(CONSTRUCTOR)) {
      addNullifiedFields(bodyBuilder, view);
    }

    if (transformConstantsSettings) {
      transformConstantsAtFieldWrites(bodyBuilder);
    }
  }

  /**
   * SootUp's TypeAssigner inserts a cast {@code #x_T = (T) x} before a statement whenever its class
   * hierarchy cannot prove that the type of {@code x} is a subtype of {@code T}, e.g. because a
   * class is not in the view ({@code HashMap} for an interface call {@code x.put(..)} on {@code
   * Map}). The bytecode has no such cast, and the copy hides the base local from the analysis: the
   * map model of Boomerang matches the base of a {@code Map.put} against the propagated fact.
   * Use {@code x} directly again and remove the cast.
   *
   * <p>CastCounter reuses one temp for all casts of the same operand to the same type, so a temp
   * is only inlined if each of its definitions is such a cast and each of its uses is in the
   * statement directly after one of them.
   */
  private void inlineArtificialCasts(Body.BodyBuilder body) {
    MutableControlFlowGraph graph = body.getControlFlowGraph();
    Map<Local, Map<Stmt, Stmt>> castsByTemp = new LinkedHashMap<>();
    Set<Local> rejected = new HashSet<>();
    for (Stmt stmt : graph.getNodes()) {
      Optional<LValue> def = stmt.getDef();
      if (def.isEmpty()
          || !(def.get() instanceof Local)
          // CastCounter names its locals #<operand>_<type>; bytecode locals cannot contain '#'
          || !((Local) def.get()).getName().startsWith(ARTIFICIAL_CAST_LOCAL)) {
        continue;
      }
      Local temp = (Local) def.get();
      Stmt user = castUser(graph, stmt, temp);
      if (user == null) {
        rejected.add(temp);
      } else {
        castsByTemp.computeIfAbsent(temp, t -> new LinkedHashMap<>()).put(stmt, user);
      }
    }
    castsByTemp.keySet().removeAll(rejected);
    for (Stmt stmt : graph.getNodes()) {
      for (Value use : stmt.getUses()) {
        Map<Stmt, Stmt> casts = castsByTemp.get(use);
        if (casts != null && !casts.containsValue(stmt) && !casts.containsKey(stmt)) {
          castsByTemp.remove(use);
        }
      }
    }

    Set<Local> removedLocals = new HashSet<>();
    for (Map.Entry<Local, Map<Stmt, Stmt>> entry : castsByTemp.entrySet()) {
      Local temp = entry.getKey();
      for (Map.Entry<Stmt, Stmt> cast : entry.getValue().entrySet()) {
        Immediate op = ((JCastExpr) ((JAssignStmt) cast.getKey()).getRightOp()).getOp();
        graph.replaceNode(cast.getValue(), cast.getValue().withNewUse(temp, op));
        graph.removeNode(cast.getKey(), true);
      }
      removedLocals.add(temp);
    }
    if (!removedLocals.isEmpty()) {
      Set<Local> locals = new LinkedHashSet<>(body.getLocals());
      locals.removeAll(removedLocals);
      body.setLocals(locals);
    }
  }

  /**
   * The statement that uses the temp of an artificial cast {@code temp = (T) x}: CastCounter
   * inserts the cast directly before it.
   *
   * @return the user, or null if the definition is not such a cast
   */
  private static Stmt castUser(MutableControlFlowGraph graph, Stmt stmt, Local temp) {
    if (!(stmt instanceof JAssignStmt)
        || !(((JAssignStmt) stmt).getRightOp() instanceof JCastExpr)
        || !(((JCastExpr) ((JAssignStmt) stmt).getRightOp()).getOp() instanceof Local)) {
      return null;
    }
    List<Stmt> succs = graph.successors(stmt);
    if (succs.size() != 1) {
      return null;
    }
    Stmt user = succs.get(0);
    if (graph.predecessors(user).size() != 1
        || user.getDef().filter(temp::equals).isPresent()
        || !user.getUses().contains(temp)) {
      return null;
    }
    return user;
  }

  private void addNopStatementsToMethod(Body.BodyBuilder body) {
    // Initial nop statement
    JNopStmt initialNop = Jimple.newNopStmt(StmtPositionInfo.getNoStmtPositionInfo());
    MutableControlFlowGraph stmtGraph = body.getControlFlowGraph();
    stmtGraph.insertBefore(stmtGraph.getStartingStmt(), initialNop);

    // Collect if-statements
    Collection<JIfStmt> ifStatements =
        stmtGraph.getNodes().stream()
            .filter(stmt -> stmt instanceof JIfStmt)
            .map(stmt -> (JIfStmt) stmt)
            .collect(Collectors.toSet());

    // Add nop statement before each if-statement branch
    for (JIfStmt ifStmt : ifStatements) {
      // Branch under if-Statement: Insert after if-statement
      List<Stmt> successors = stmtGraph.successors(ifStmt);
      if (!successors.isEmpty()) {
        Stmt fallsThroughSuccessor = successors.get(JIfStmt.FALSE_BRANCH_IDX);

        JNopStmt nopAfterIfStmt = Jimple.newNopStmt(ifStmt.getPositionInfo());
        stmtGraph.insertBefore(fallsThroughSuccessor, nopAfterIfStmt);
      }

      // Branch for target: For if-statements, there is always exactly one target
      Stmt target = successors.get(JIfStmt.TRUE_BRANCH_IDX);
      JNopStmt nopBeforeTarget = Jimple.newNopStmt(target.getPositionInfo());
      stmtGraph.insertBefore(target, nopBeforeTarget);
    }
  }

  private void transformConstantsAtFieldWrites(Body.BodyBuilder body) {
    Collection<Stmt> stmtsWithConstants = getStatementsWithConstants(body);
    for (Stmt stmt : stmtsWithConstants) {
      if (stmt instanceof JAssignStmt) {
        /* Transform simple assignments to two assignment steps:
         * - value = 10;
         * becomes
         * - varReplacer = 10;
         * - value = varReplacer;
         */
        JAssignStmt assignStmt = (JAssignStmt) stmt;

        LValue leftOp = assignStmt.getLeftOp();
        Value rightOp = assignStmt.getRightOp();

        if (isFieldRef(leftOp)
            && rightOp instanceof Constant
            && !(rightOp instanceof ClassConstant)) {
          String label = LABEL + replaceCounter++;
          Local local = Jimple.newLocal(label, rightOp.getType());
          JAssignStmt newAssignStmt = Jimple.newAssignStmt(local, rightOp, stmt.getPositionInfo());

          body.addLocal(local);
          body.getControlFlowGraph().insertBefore(stmt, newAssignStmt);

          JAssignStmt updatedAssignStmt =
              Jimple.newAssignStmt(leftOp, local, stmt.getPositionInfo());
          body.getControlFlowGraph().replaceNode(stmt, updatedAssignStmt);
        }
      }

      if (stmt.isInvokableStmt()) {
        /* Extract constant arguments to new assignments
         * - method(10)
         * becomes
         * - varReplacer = 10
         * - method(varReplacer)
         */

        InvokableStmt invStmt = stmt.asInvokableStmt();
        Optional<AbstractInvokeExpr> InvokeExprOpt = invStmt.getInvokeExpr();

        if (InvokeExprOpt.isPresent()) {
          if (filterTransformableInvokeExprs(stmt)) {
            transformInInvokeExprs(body, stmt, InvokeExprOpt);
          }
        }
      }

      if (stmt instanceof JReturnStmt) {
        /* Transform return stmtsWithConstants into two stmtsWithConstants
         * - return 10
         * becomes
         * - varReplacer = 10
         * - return varReplacer
         */
        JReturnStmt returnStmt = (JReturnStmt) stmt;

        String label = LABEL + replaceCounter++;
        Local local = Jimple.newLocal(label, returnStmt.getOp().getType());
        JAssignStmt assignStmt =
            Jimple.newAssignStmt(local, returnStmt.getOp(), returnStmt.getPositionInfo());

        body.addLocal(local);
        body.getControlFlowGraph().insertBefore(stmt, assignStmt);

        JReturnStmt newReturnStmt = Jimple.newReturnStmt(local, returnStmt.getPositionInfo());
        body.getControlFlowGraph().replaceNode(stmt, newReturnStmt);
      }
    }
  }

  protected boolean filterTransformableInvokeExprs(@NonNull Stmt stmt) {
    return true;
  }

  private void transformInInvokeExprs(
      Body.BodyBuilder body, Stmt stmt, Optional<AbstractInvokeExpr> InvokeExprOpt) {
    List<Immediate> newArgs = new ArrayList<>();
    AbstractInvokeExpr invokeExpr = InvokeExprOpt.get();
    for (int i = 0; i < invokeExpr.getArgCount(); i++) {
      Immediate arg = invokeExpr.getArg(i);

      if (arg instanceof Constant && !(arg instanceof ClassConstant)) {
        String label = LABEL + replaceCounter++;
        Local paramLocal = Jimple.newLocal(label, arg.getType());
        JAssignStmt newAssignStmt = Jimple.newAssignStmt(paramLocal, arg, stmt.getPositionInfo());

        body.addLocal(paramLocal);
        body.getControlFlowGraph().insertBefore(stmt, newAssignStmt);
        newArgs.add(paramLocal);
      } else {
        newArgs.add(arg);
      }
    }

    // Update the invoke expression with new arguments
    AbstractInvokeExpr newInvokeExpr;
    if (invokeExpr instanceof JStaticInvokeExpr) {
      newInvokeExpr = ((JStaticInvokeExpr) invokeExpr).withArgs(newArgs);
    } else if (invokeExpr instanceof AbstractInstanceInvokeExpr) {
      newInvokeExpr = ((AbstractInstanceInvokeExpr) invokeExpr).withArgs(newArgs);
    } else if (invokeExpr instanceof JDynamicInvokeExpr) {
      newInvokeExpr = ((JDynamicInvokeExpr) invokeExpr).withMethodArgs(newArgs);
    } else {
      throw new IllegalStateException("unknown InvokeExpr.");
    }

    if (stmt instanceof JInvokeStmt) {
      JInvokeStmt newStmt = ((JInvokeStmt) stmt).withInvokeExpr(newInvokeExpr);
      body.getControlFlowGraph().replaceNode(stmt, newStmt);
    } else if (stmt instanceof JAssignStmt) {
      JAssignStmt newStmt = ((JAssignStmt) stmt).withRValue(newInvokeExpr);
      body.getControlFlowGraph().replaceNode(stmt, newStmt);
    }
  }

  private Collection<Stmt> getStatementsWithConstants(Body.BodyBuilder body) {
    Collection<Stmt> result = new HashSet<>();

    // Assign statements: If the right side is a constant
    // Consider arguments of invoke expressions
    // Check for constant return values
    body.getStmts()
        .forEach(
            stmt -> {
              if (stmt instanceof JAssignStmt) {
                JAssignStmt assignStmt = (JAssignStmt) stmt;

                if (isFieldRef(assignStmt.getLeftOp())
                    && assignStmt.getRightOp() instanceof Constant) {
                  result.add(stmt);
                }
              }
              if (stmt.isInvokableStmt()) {
                InvokableStmt invokableStmt = stmt.asInvokableStmt();
                if (invokableStmt.getInvokeExpr().isPresent()) {
                  Optional<AbstractInvokeExpr> invokeExpr = invokableStmt.getInvokeExpr();
                  if (invokeExpr.isPresent()) {
                    for (Value arg : invokeExpr.get().getArgs()) {
                      if (arg instanceof Constant) {
                        result.add(stmt);
                      }
                    }
                  }
                }
              }
              if (stmt instanceof JReturnStmt) {
                JReturnStmt returnStmt = (JReturnStmt) stmt;
                if (returnStmt.getOp() instanceof Constant) {
                  result.add(stmt);
                }
              }
            });

    return result;
  }

  private boolean isFieldRef(Value value) {
    return value instanceof JInstanceFieldRef
        || value instanceof JStaticFieldRef
        || value instanceof JArrayRef;
  }

  private void addNullifiedFields(Body.BodyBuilder bodyBuilder, View view) {
    ClassType classType = bodyBuilder.getMethodSignature().getDeclClassType();
    Optional<? extends SootClass> sootClass = view.getClass(classType);

    if (sootClass.isEmpty()) {
      return;
    }

    Collection<FieldSignature> allFields =
        sootClass.get().getFields().stream()
            .map(SootField::getSignature)
            .collect(Collectors.toSet());
    Collection<FieldSignature> definedFields = getDefinedFields(bodyBuilder);

    for (FieldSignature fieldSignature : allFields) {
      if (definedFields.contains(fieldSignature)) {
        continue;
      }

      Optional<? extends SootField> field =
          sootClass.get().getField(fieldSignature.getSubSignature());
      if (field.isEmpty()) {
        continue;
      }

      if (field.get().isStatic() || field.get().isFinal()) {
        continue;
      }

      // TODO Consider only Ref types or all types?
      if (field.get().getType() instanceof ReferenceType) {
        JInstanceFieldRef nullifiedFieldRef =
            Jimple.newInstanceFieldRef(bodyBuilder.build().getThisLocal(), fieldSignature);
        JAssignStmt nullifiedFieldStmt =
            Jimple.newAssignStmt(
                nullifiedFieldRef,
                NullConstant.getInstance(),
                StmtPositionInfo.getNoStmtPositionInfo());

        Optional<Stmt> firstNonIdentityStmt = findFirstNonIdentityStmt(bodyBuilder);
        if (firstNonIdentityStmt.isPresent()) {
          bodyBuilder.getControlFlowGraph().insertBefore(firstNonIdentityStmt.get(), nullifiedFieldStmt);
        } else {
          bodyBuilder.getControlFlowGraph().addNode(nullifiedFieldStmt);
        }
      }
    }
  }

  private Collection<FieldSignature> getDefinedFields(Body.BodyBuilder bodyBuilder) {
    Collection<FieldSignature> definedFields = new LinkedHashSet<>();

    for (Stmt stmt : bodyBuilder.getStmts()) {
      if (stmt instanceof JAssignStmt) {
        LValue leftOp = ((JAssignStmt) stmt).getLeftOp();

        if (leftOp instanceof JInstanceFieldRef) {
          JInstanceFieldRef fieldRef = (JInstanceFieldRef) leftOp;

          definedFields.add(fieldRef.getFieldSignature());
        }
      }
    }

    return definedFields;
  }

  private Optional<Stmt> findFirstNonIdentityStmt(Body.BodyBuilder bodyBuilder) {
    for (Stmt stmt : bodyBuilder.getStmts()) {
      if (stmt instanceof JIdentityStmt) {
        continue;
      }

      return Optional.of(stmt);
    }

    return Optional.empty();
  }
}
