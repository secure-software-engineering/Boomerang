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

import java.util.Optional;
import java.util.stream.Stream;
import org.jspecify.annotations.NonNull;
import sootup.callgraph.ClassHierarchyAnalysisAlgorithm;
import sootup.core.jimple.basic.StmtPositionInfo;
import sootup.core.jimple.common.expr.AbstractInvokeExpr;
import sootup.core.jimple.common.expr.JVirtualInvokeExpr;
import sootup.core.jimple.common.stmt.InvokableStmt;
import sootup.core.jimple.common.stmt.JInvokeStmt;
import sootup.core.model.SootMethod;
import sootup.core.signatures.MethodSignature;
import sootup.core.types.VoidType;
import sootup.core.views.View;

/**
 * A CHA call graph that also resolves {@code t.start()} on {@code java.lang.Thread} itself to the
 * {@code run()} methods {@code t} may dispatch to.
 *
 * <p>SootUp adds the implicit edge from {@code Thread#start} to {@code run} only if the declaring
 * class of the called {@code start()} is a strict subclass of {@code Thread}: it checks the
 * superclasses of that class, which do not contain the class itself. So {@code Thread t = new
 * Thread(r); t.start()} gets no edge to {@code Thread#run}, and nothing reaches {@code r.run()}.
 * This class resolves such calls to {@code start()} and {@code run()} at the call statement
 * itself.
 */
public class ThreadAwareClassHierarchyAnalysisAlgorithm extends ClassHierarchyAnalysisAlgorithm {

  private static final String START = "start";
  private static final String RUN = "run";

  public ThreadAwareClassHierarchyAnalysisAlgorithm(@NonNull View view) {
    super(view);
  }

  @NonNull
  @Override
  protected Stream<MethodSignature> resolveCall(SootMethod method, InvokableStmt invokableStmt) {
    Stream<MethodSignature> targets = super.resolveCall(method, invokableStmt);
    Optional<AbstractInvokeExpr> invokeExpr = invokableStmt.getInvokeExpr();
    if (invokeExpr.isEmpty() || !invokeExpr.get().isJVirtualInvokeExpr()) {
      return targets;
    }
    MethodSignature signature = invokeExpr.get().getMethodSignature();
    if (!signature.getDeclClassType().equals(threadType)
        || !signature.getName().equals(START)
        || !signature.getParameterTypes().isEmpty()
        || !signature.getType().equals(VoidType.getInstance())) {
      return targets;
    }
    MethodSignature runSignature =
        new MethodSignature(
            signature.getDeclClassType(), RUN, signature.getParameterTypes(), signature.getType());
    JVirtualInvokeExpr runExpr =
        invokeExpr.get().asJVirtualInvokeExpr().withMethodSignature(runSignature);
    InvokableStmt runStmt =
        new JInvokeStmt(runExpr, StmtPositionInfo.getNoStmtPositionInfo());
    return Stream.concat(
        targets,
        super.resolveCall(method, runStmt).filter(run -> view.getMethod(run).isPresent()));
  }
}
