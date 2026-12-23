//! One tokio runtime for the process; platform code calls in from its own threads.

use std::sync::OnceLock;

use tokio::runtime::Runtime;

pub fn get() -> &'static Runtime {
    static RUNTIME: OnceLock<Runtime> = OnceLock::new();
    RUNTIME.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .thread_name("radiocove-rt")
            .enable_all()
            .build()
            .expect("tokio runtime")
    })
}

/// Runs a future to completion from a non-async thread.
pub fn block_on<F: std::future::Future>(future: F) -> F::Output {
    get().block_on(future)
}
