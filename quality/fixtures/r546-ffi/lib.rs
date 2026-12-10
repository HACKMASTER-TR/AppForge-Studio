//! Standalone research FFI, not yet wired to JSI. All pointers require
//! valid caller-owned memory for the documented call lifetime.
use std::slice;
const LIMIT: usize = 16 * 1024 * 1024;
pub struct Owned(Vec<u8>);
#[no_mangle]
pub unsafe extern "C" fn r546_sum(p: *const u8, len: usize, out: *mut u64) -> i32 {
    if out.is_null() || len > LIMIT || (len != 0 && p.is_null()) { return 1; }
    let input = if len == 0 { &[] } else { unsafe { slice::from_raw_parts(p,len) } };
    let sum = input.iter().map(|&v| u64::from(v)).sum();
    unsafe { out.write(sum) }; 0
}
#[no_mangle]
pub unsafe extern "C" fn r546_copy(p: *const u8, len: usize) -> *mut Owned {
    if len > LIMIT || (len != 0 && p.is_null()) { return std::ptr::null_mut(); }
    let mut data = Vec::new();
    if data.try_reserve_exact(len).is_err() { return std::ptr::null_mut(); }
    if len != 0 { data.extend_from_slice(unsafe { slice::from_raw_parts(p,len) }); }
    Box::into_raw(Box::new(Owned(data)))
}
#[no_mangle]
pub unsafe extern "C" fn r546_data(h: *mut Owned, len: *mut usize) -> *mut u8 {
    if h.is_null() || len.is_null() { return std::ptr::null_mut(); }
    let data = &mut unsafe { &mut *h }.0;
    unsafe { len.write(data.len()) };
    data.as_mut_ptr()
}
// Exactly one caller owns the live handle. Free once, after every borrow ends.
#[no_mangle]
pub unsafe extern "C" fn r546_free(h: *mut Owned) {
    if !h.is_null() { drop(unsafe { Box::from_raw(h) }); }
}
