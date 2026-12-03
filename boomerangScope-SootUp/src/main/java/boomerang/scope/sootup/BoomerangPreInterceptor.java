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
import sootup.core.interceptor.BodyInterceptor;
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
import sootup.core.jimple.common.expr.JDynamicInvokeExpr;
import sootup.core.jimple.common.expr.JStaticInvokeExpr;
import sootup.core.jimple.common.ref.JArrayRef;
import sootup.core.jimple.common.ref.JInstanceFieldRef;
import sootup.core.jimple.common.ref.JParameterRef;
import sootup.core.jimple.common.ref.JStaticFieldRef;
import sootup.core.jimple.common.stmt.*;
import sootup.core.model.Body;
import sootup.core.model.SootClass;
import sootup.core.model.SootField;
import sootup.core.signatures.FieldSignature;
import sootup.core.types.ClassType;
import sootup.core.types.ReferenceType;
import sootup.core.views.View;

public class BoomerangPreInterceptor implements BodyInterceptor {

  private final boolean transformConstantsSettings;

  private static final String CONSTRUCTOR = "<init>";
  private static final String LABEL = "varReplacer";
  private int replaceCounter = 0;

  public BoomerangPreInterceptor() {
    this(true);
  }

  public BoomerangPreInterceptor(boolean transformConstantsSettings) {
    this.transformConstantsSettings = transformConstantsSettings;
  }

  @Override
  public void interceptBody(Body.@NonNull BodyBuilder bodyBuilder, @NonNull View view) {
    separateReassignedParameters(bodyBuilder);
    addNopStatementsToMethod(bodyBuilder);

    if (bodyBuilder.getMethodSignature().getName().equals(CONSTRUCTOR)) {
      addNullifiedFields(bodyBuilder, view);
    }

    if (transformConstantsSettings) {
      transformConstantsAtFieldWrites(bodyBuilder);
    }
  }

  /**
   * Gives each reassigned parameter {@code p} an identity local {@code p$param} that is never
   * redefined, plus a copy {@code p = p$param}, so that values the callee assigns to {@code p} are
   * not mapped back to the caller's argument.
   */
  private void separateReassignedParameters(Body.BodyBuilder body) {
    MutableControlFlowGraph stmtGraph = body.getControlFlowGraph();

    // The identity statements open the starting block. This runs before addNopStatementsToMethod
    // inserts the initial nop, so they come first.
    List<JIdentityStmt> identityStmts = new ArrayList<>();
    for (Stmt stmt : stmtGraph.getStartingStmtBlock().getStmts()) {
      if (!(stmt instanceof JIdentityStmt)) {
        break;
      }
      identityStmts.add((JIdentityStmt) stmt);
    }
    if (identityStmts.isEmpty()) {
      return;
    }
    Stmt lastIdentityStmt = identityStmts.get(identityStmts.size() - 1);

    // Locals that are defined anywhere besides the identity statements, collected in one pass
    Set<Stmt> openingStmts = new HashSet<>(identityStmts);
    Set<LValue> redefined = new HashSet<>();
    for (Stmt stmt : body.getStmts()) {
      if (!openingStmts.contains(stmt)) {
        stmt.getDef().ifPresent(redefined::add);
      }
    }

    Set<String> localNames =
        body.getLocals().stream().map(Local::getName).collect(Collectors.toSet());
    List<JAssignStmt> copies = new ArrayList<>();

    for (JIdentityStmt identityStmt : identityStmts) {
      if (!(identityStmt.getRightOp() instanceof JParameterRef)) {
        continue;
      }
      Local parameter = identityStmt.getLeftOp();
      if (!redefined.contains(parameter)) {
        continue;
      }

      String name = parameter.getName() + "$param";
      while (localNames.contains(name)) {
        name = name + "_";
      }
      localNames.add(name);
      Local original = Jimple.newLocal(name, parameter.getType());
      body.addLocal(original);

      JIdentityStmt renamed = identityStmt.withLocal(original);
      stmtGraph.replaceNode(identityStmt, renamed);
      if (identityStmt == lastIdentityStmt) {
        lastIdentityStmt = renamed;
      }
      copies.add(Jimple.newAssignStmt(parameter, original, identityStmt.getPositionInfo()));
    }

    // Insert after the last identity statement, which nothing branches to, so a loop at the start
    // of the method cannot re-execute the copies.
    Stmt insertionPoint = lastIdentityStmt;
    for (JAssignStmt copy : copies) {
      stmtGraph.insertAfter(insertionPoint, copy);
      insertionPoint = copy;
    }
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
        .forEach(stmt -> {
          if (stmt instanceof JAssignStmt) {
            JAssignStmt assignStmt = (JAssignStmt) stmt;

            if (isFieldRef(assignStmt.getLeftOp()) && assignStmt.getRightOp() instanceof Constant) {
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
          bodyBuilder
              .getControlFlowGraph()
              .insertBefore(firstNonIdentityStmt.get(), nullifiedFieldStmt);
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
