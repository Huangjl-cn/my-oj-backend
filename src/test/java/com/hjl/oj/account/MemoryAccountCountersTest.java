package com.hjl.oj.account;

class MemoryAccountCountersTest extends AccountCountersContract {

    private final MemoryAccountCounters counters = new MemoryAccountCounters(now::get);

    @Override
    protected AccountCounters counters() {
        return counters;
    }
}
