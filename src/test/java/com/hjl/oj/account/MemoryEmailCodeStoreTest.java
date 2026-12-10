package com.hjl.oj.account;

class MemoryEmailCodeStoreTest extends EmailCodeStoreContract {

    private final MemoryEmailCodeStore store = new MemoryEmailCodeStore(now::get);

    @Override
    protected EmailCodeStore store() {
        return store;
    }

    @Override
    protected void passTime(long millis) {
        now.addAndGet(millis);
    }
}
