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
import boomerang.scope.test.MethodSignature
import boomerang.scope.test.SyntheticNopAssertions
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
  def entryNopIsTheOnlyStartPoint(): Unit = {
    // the handler starts with the caught exception and is no start point
    val entry = SyntheticNopAssertions.assertEntryNop(
      cfgOf("methodWithHandler", integerType, java.util.List.of(integerType))
    )
    Assertions.assertTrue(entry.getNext.isIdentityStmt)
  }

  @Test
  def entryNopPrecedesACallAsFirstStatement(): Unit = {
    val entry = SyntheticNopAssertions.assertEntryNop(cfgOf("delegate", integerType, java.util.List.of()))
    Assertions.assertTrue(entry.getNext.containsInvokeExpr)
  }

  @Test
  def entryNopPrecedesALoopHead(): Unit = {
    // the first statement is reached from the entry nop and from the back edge
    Assertions.assertEquals(
      2L,
      SyntheticNopAssertions.countEdgesIntoFirstStatement(cfgOf("loopAtStart", voidType, java.util.List.of()))
    )
  }

  @Test
  def branchesOfAnIfStatementHaveEdgesOfTheirOwn(): Unit = {
    // Opal's TAC has no if statement for emptyBranch, whose branches both lead to the return
    SyntheticNopAssertions.assertBranchNops(cfgOf("emptyBranch", voidType, java.util.List.of(integerType)))
    Assertions.assertTrue(
      SyntheticNopAssertions.assertBranchNops(cfgOf("loopAtStart", voidType, java.util.List.of())) > 0
    )
  }

  @Test
  def branchTargetHasASingleIncomingEdge(): Unit = {
    // `flag = !flag` may compile to a second if statement
    Assertions.assertTrue(
      SyntheticNopAssertions.assertBranchNops(cfgOf("joinBeforeCall", integerType, java.util.List.of(integerType))) > 0
    )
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
