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

public class FlowFunctionOptions {

  private final FlowFunctionOptionsBuilder builder;

  protected FlowFunctionOptions(FlowFunctionOptionsBuilder builder) {
    this.builder = builder;
  }

  public static FlowFunctionOptionsBuilder builder() {
    return new FlowFunctionOptionsBuilder();
  }

  public static FlowFunctionOptions DEFAULT() {
    return new FlowFunctionOptionsBuilder().build();
  }

  public boolean trackFields() {
    return builder.trackFields;
  }

  public boolean includeInnerClassFields() {
    return builder.includeInnerClassFields;
  }

  public boolean throwFlows() {
    return builder.throwFlows;
  }

  public boolean trackReturnOfInstanceOf() {
    return builder.trackReturnOfInstanceOf;
  }

  public boolean killDeadLocals() {
    return builder.killDeadLocals;
  }

  public static class FlowFunctionOptionsBuilder {

    private boolean trackFields;
    private boolean includeInnerClassFields;
    private boolean throwFlows;
    private boolean trackReturnOfInstanceOf;
    private boolean killDeadLocals;

    protected FlowFunctionOptionsBuilder() {
      this.trackFields = true;
      this.includeInnerClassFields = true;
      this.throwFlows = false;
      this.trackReturnOfInstanceOf = false;
      this.killDeadLocals = true;
    }

    public FlowFunctionOptions build() {
      return new FlowFunctionOptions(this);
    }

    public FlowFunctionOptionsBuilder enableTrackFields(boolean trackFields) {
      this.trackFields = trackFields;
      return this;
    }

    public FlowFunctionOptionsBuilder enableIncludeInnerClassFields(
        boolean includeInnerClassFields) {
      this.includeInnerClassFields = includeInnerClassFields;
      return this;
    }

    public FlowFunctionOptionsBuilder enableThrowFlows(boolean throwFlows) {
      this.throwFlows = throwFlows;
      return this;
    }

    public FlowFunctionOptionsBuilder enableTrackReturnOfInstanceOf(
        boolean trackReturnOfInstanceOf) {
      this.trackReturnOfInstanceOf = trackReturnOfInstanceOf;
      return this;
    }
  
    /**
     * Drops a fact of a local in the forward analysis at the first statement after the local's
     * last read, see {@link LiveLocals}. Facts derived from it, e.g. through a field store, are
     * kept. A local whose value no path reads anymore therefore has no fact at the statements after
     * it, e.g. for an alias query there. {@code this}, the parameters and statics are always kept.
     *
     * <p>Enabled by default. It saves most of the work for IR with a fresh local for every value,
     * as SootUp and Opal produce it.
     */
    public FlowFunctionOptionsBuilder enableKillDeadLocals(boolean killDeadLocals) {
      this.killDeadLocals = killDeadLocals;
      return this;
    }
  }
}
