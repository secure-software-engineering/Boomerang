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

import boomerang.scope.AllocVal;
import boomerang.scope.ControlFlowGraph.Edge;
import com.google.common.base.Objects;
import java.util.List;

/**
 * Forward query for an element of a multi-dimensional array. A multi-dimensional array allocation
 * also allocates its sub-arrays, so the query tracks the allocation with the accessed indices,
 * outermost first, on its field stack.
 */
public class ForwardQueryMultiDimensionalArray extends ForwardQueryArray {

  private final List<Integer> indices;

  public ForwardQueryMultiDimensionalArray(
      Edge stmt, AllocVal variable, Integer index1, Integer index2) {
    this(stmt, variable, List.of(index1, index2));
  }

  public ForwardQueryMultiDimensionalArray(Edge stmt, AllocVal variable, List<Integer> indices) {
    super(stmt, variable, indices.get(0));
    if (indices.size() < 2) {
      throw new IllegalArgumentException("Expected at least two indices, got " + indices);
    }
    this.indices = List.copyOf(indices);
  }

  @Override
  public String toString() {
    return "ArrayForwardQuery: " + super.toString() + " Indices: " + indices;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (!super.equals(o)) {
      return false;
    }
    ForwardQueryMultiDimensionalArray that = (ForwardQueryMultiDimensionalArray) o;
    return Objects.equal(indices, that.indices);
  }

  @Override
  public int hashCode() {
    return Objects.hashCode(super.hashCode(), indices);
  }

  public Integer getIndex1() {
    return indices.get(0);
  }

  public Integer getIndex2() {
    return indices.get(1);
  }

  /** The accessed indices, outermost first. */
  public List<Integer> getIndices() {
    return indices;
  }
}
