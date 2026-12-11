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
package boomerang.scope.opal

import boomerang.scope.ControlFlowGraph
import boomerang.scope.opal.tac.OpalMethod
import boomerang.scope.test.ControlFlowGraphAssertions
import boomerang.scope.test.MethodSignature
import boomerang.scope.test.targets.ControlFlowGraphTarget
import boomerang.scope.test.targets.StartPointTarget
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.opalj.br.IntegerType
import org.opalj.br.VoidType

class OpalControlFlowGraphTest {

  private val integerType = IntegerType.toJVMTypeName

  @Test
  def controlFlowGraphTest(): Unit = {
    val opalSetup = new OpalSetup()
    opalSetup.setupOpal(classOf[ControlFlowGraphTarget].getName)

    val signature = new MethodSignature(
      classOf[ControlFlowGraphTarget].getName,
      "compute",
      integerType
    )
    val method = opalSetup.resolveMethod(signature)
    val opalMethod = OpalMethod.of(method, opalSetup.project.get)

    val cfg = opalMethod.getControlFlowGraph
    Assertions.assertTrue(cfg.getStatements.size() > 0)
    Assertions.assertEquals(1, cfg.getStartPoints.size())
    Assertions.assertEquals(2, cfg.getEndPoints.size())

    cfg.getEndPoints.forEach(stmt => {
      Assertions.assertTrue(stmt.isReturnStmt)
    })
  }

  @Test
  def firstStatementIsTheOnlyStartPoint(): Unit = {
    // the handler starts with the caught exception and is no start point
    val cfg = cfgOf("methodWithHandler", integerType, java.util.List.of(integerType))
    val start = ControlFlowGraphAssertions.assertSingleStartPoint(cfg)
    Assertions.assertTrue(start.isIdentityStmt)
    Assertions.assertTrue(cfg.getPredsOf(start).isEmpty)
  }

  @Test
  def callCanBeTheStartPoint(): Unit = {
    val start = ControlFlowGraphAssertions.assertSingleStartPoint(cfgOf("delegate", integerType, java.util.List.of()))
    Assertions.assertTrue(start.containsInvokeExpr)
  }

  @Test
  def loopHeadCanBeTheStartPoint(): Unit = {
    // the start point is entered on its entry edge and on the back edge
    val cfg = cfgOf("loopAtStart", voidType, java.util.List.of())
    val start = ControlFlowGraphAssertions.assertSingleStartPoint(cfg)
    Assertions.assertEquals(1, cfg.getPredsOf(start).size())
  }

  @Test
  def incomingEdgesFollowThePredecessors(): Unit = {
    ControlFlowGraphAssertions.assertIncomingEdges(
      cfgOf("joinBeforeCall", integerType, java.util.List.of(integerType))
    )
    ControlFlowGraphAssertions.assertIncomingEdges(cfgOf("loopAtStart", voidType, java.util.List.of()))
  }

  private val voidType = VoidType.toJVMTypeName

  private def cfgOf(name: String, returnType: String, params: java.util.List[String]): ControlFlowGraph = {
    val opalSetup = new OpalSetup()
    opalSetup.setupOpal(classOf[StartPointTarget].getName)

    val signature = new MethodSignature(classOf[StartPointTarget].getName, name, returnType, params)
    val method = opalSetup.resolveMethod(signature)
    OpalMethod.of(method, opalSetup.project.get).getControlFlowGraph
  }
}
