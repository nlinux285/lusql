package com.algebra.lusql.harness.contract;

import com.algebra.lusql.harness.HarnessException;

/** A Stage form is incomplete, has a wrong value, or is not valid JSON. */
public class ContractException extends HarnessException {

    public ContractException(String message) {
        super(message);
    }
}
