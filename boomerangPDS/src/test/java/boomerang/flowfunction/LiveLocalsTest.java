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
package boomerang.flowfunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import boomerang.scope.Method;
import boomerang.scope.Statement;
import boomerang.scope.Val;
import boomerang.utils.MethodWrapper;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import test.TestingFramework;

/**
 * Liveness on the IR of the frontend that {@code -DtestSetup} selects. The frontends name and copy
 * locals differently, so the tests find a local through the statement that reads it, e.g. the
 * argument of a call to {@link #use(Object)}, not by its name.
 */
public class LiveLocalsTest {

  private static Object sink;
  private static boolean flag;
  private Object field;

  private TestingFramework testingFramework;

  @AfterEach
  public void cleanUp() {
    if (testingFramework != null) {
      testingFramework.cleanUp();
    }
  }

  @Test
  public void localIsDeadAfterItsLastRead() {
    Method method = method("lastRead");
    Statement call = single(method, isCallTo("use"));
    Val local = call.getInvokeExpr().getArg(0);
    LiveLocals liveLocals = new LiveLocals();

    for (Statement pred : method.getControlFlowGraph().getPredsOf(call)) {
      assertFalse(liveLocals.isDeadAfter(method, pred, local), "live before " + call);
    }
    assertTrue(liveLocals.isDeadAfter(method, call, local));
    assertTrue(
        liveLocals.isDeadAfter(method, single(method, Statement::isStaticFieldStore), local));
  }

  @Test
  public void factEndsOnTheEdgeAfterTheLastRead() {
    Method method = method("lastRead");
    Statement call = single(method, isCallTo("use"));
    Statement store = single(method, Statement::isStaticFieldStore);
    Val local = call.getInvokeExpr().getArg(0);
    LiveLocals liveLocals = new LiveLocals();

    // the last read keeps the fact on its outgoing edge, the statement after it ends it
    assertFalse(liveLocals.isDeadBefore(method, call, local));
    assertTrue(liveLocals.isDeadBefore(method, store, local));
  }

  private void lastRead() {
    Object a = new Object();
    use(a);
    sink = null;
  }

  @Test
  public void writeEndsLiveness() {
    Method method = method("overwrite");
    List<Statement> calls = all(method, isCallTo("use"));
    assertEquals(2, calls.size());
    Val first = calls.get(0).getInvokeExpr().getArg(0);

    // whether or not the frontend reuses the local for the second object
    assertTrue(new LiveLocals().isDeadAfter(method, calls.get(0), first));
  }

  private void overwrite() {
    Object a = new Object();
    use(a);
    a = new Object();
    use(a);
  }

  @Test
  public void localIsLiveThroughALoopBeforeItsRead() {
    Method method = method("loop");
    Statement call = single(method, isCallTo("use"));
    Val local = call.getInvokeExpr().getArg(0);
    LiveLocals liveLocals = new LiveLocals();

    assertFalse(
        liveLocals.isDeadAfter(method, single(method, Statement::isStaticFieldStore), local));
    for (Statement ifStatement : all(method, Statement::isIfStmt)) {
      assertFalse(liveLocals.isDeadAfter(method, ifStatement, local));
    }
    assertTrue(liveLocals.isDeadAfter(method, call, local));
  }

  private void loop() {
    Object a = new Object();
    for (int i = 0; i < 3; i++) {
      sink = null;
    }
    use(a);
  }

  @Test
  public void localIsLiveIfOneBranchReadsIt() {
    Method method = method("branch");
    Statement call = single(method, isCallTo("use"));
    Val local = call.getInvokeExpr().getArg(0);
    LiveLocals liveLocals = new LiveLocals();

    for (Statement ifStatement : all(method, Statement::isIfStmt)) {
      assertFalse(liveLocals.isDeadAfter(method, ifStatement, local));
    }
    assertTrue(
        liveLocals.isDeadAfter(method, single(method, Statement::isStaticFieldStore), local));
  }

  private void branch() {
    Object a = new Object();
    if (flag) {
      use(a);
    }
    sink = null;
  }

  @Test
  public void baseOfAFieldLoadIsRead() {
    Method method = method("fieldLoad");
    Statement load = single(method, Statement::isFieldLoad);
    Val base = load.getFieldLoad().getBase();
    LiveLocals liveLocals = new LiveLocals();

    assertTrue(LiveLocals.reads(load, base));
    assertFalse(
        liveLocals.isDeadAfter(method, single(method, Statement::isStaticFieldStore), base));
    assertTrue(liveLocals.isDeadAfter(method, load, base));
  }

  private void fieldLoad() {
    LiveLocalsTest t = new LiveLocalsTest();
    sink = null;
    use(t.field);
  }

  @Test
  public void baseOfAFieldStoreIsRead() {
    Method method = method("fieldStore");
    Statement store = single(method, Statement::isFieldStore);
    Val base = store.getFieldStore().getBase();
    Val stored = store.getRightOp();
    LiveLocals liveLocals = new LiveLocals();

    assertTrue(LiveLocals.reads(store, base));
    assertTrue(LiveLocals.reads(store, stored));
    assertFalse(
        liveLocals.isDeadAfter(method, single(method, Statement::isStaticFieldStore), base));
    assertTrue(liveLocals.isDeadAfter(method, store, base));
    assertTrue(liveLocals.isDeadAfter(method, store, stored));
  }

  private void fieldStore() {
    LiveLocalsTest t = new LiveLocalsTest();
    Object a = new Object();
    sink = null;
    t.field = a;
  }

  @Test
  public void thisAndParametersAreNeverDead() {
    Method method = method("parameter", "java.lang.Object");
    Statement store = single(method, Statement::isStaticFieldStore);
    LiveLocals liveLocals = new LiveLocals();

    assertFalse(liveLocals.isDeadAfter(method, store, method.getThisLocal()));
    assertFalse(liveLocals.isDeadAfter(method, store, method.getParameterLocal(0)));
  }

  private void parameter(Object p) {
    sink = null;
    // Soot's test setup needs a call graph with at least one edge
    use(null);
  }

  @Test
  public void staticFieldIsNeverDead() {
    Method method = method("lastRead");
    Statement store = single(method, Statement::isStaticFieldStore);
    Val staticField = store.getStaticField().asStaticFieldVal();

    assertFalse(new LiveLocals().isDeadAfter(method, store, staticField));
  }

  private static void use(Object o) {}

  private Method method(String name, String... parameters) {
    testingFramework = new TestingFramework();
    testingFramework.getFrameworkScope(
        new MethodWrapper(getClass().getName(), name, MethodWrapper.VOID, List.of(parameters)));
    return testingFramework.getTestMethod();
  }

  private static Predicate<Statement> isCallTo(String name) {
    return s ->
        s.containsInvokeExpr() && s.getInvokeExpr().getDeclaredMethod().getName().equals(name);
  }

  private static List<Statement> all(Method method, Predicate<Statement> predicate) {
    return method.getControlFlowGraph().getStatements().stream()
        .filter(predicate)
        .collect(Collectors.toList());
  }

  private static Statement single(Method method, Predicate<Statement> predicate) {
    List<Statement> matches = all(method, predicate);
    assertEquals(1, matches.size(), "matching statements in " + method);
    return matches.get(0);
  }
}
