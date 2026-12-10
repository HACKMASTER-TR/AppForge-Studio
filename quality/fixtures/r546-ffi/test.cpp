#include <cassert>
#include <cstdint>
#include <cstddef>
#include <memory>
#include <thread>
#include <vector>
#include <iostream>
extern "C" {
struct Owned;
int r546_sum(const uint8_t*,size_t,uint64_t*);
Owned* r546_copy(const uint8_t*,size_t);
uint8_t* r546_data(Owned*,size_t*);
void r546_free(Owned*);
}
using Handle=std::unique_ptr<Owned,decltype(&r546_free)>;
int main(){
 uint64_t sum=0;
 assert(r546_sum(nullptr,0,&sum)==0 && sum==0);
 assert(r546_sum(nullptr,1,&sum)!=0);
 assert(r546_sum(nullptr,0,nullptr)!=0);
 assert(r546_copy(nullptr,1)==nullptr);
 assert(r546_copy(nullptr,16*1024*1024+1)==nullptr);
 std::vector<uint8_t> source(1024*1024,42);
 assert(r546_sum(source.data(),source.size(),&sum)==0 && sum==42ULL*source.size());
 for(int i=0;i<100;i++){
   Handle h(r546_copy(source.data(),source.size()),r546_free);assert(h);
   source[0]=43;
   std::thread worker([owned=std::move(h)]() mutable {
      size_t len=0; auto* data=r546_data(owned.get(),&len);
      assert(data && len==1024*1024 && data[0]==42);
      data[0]=99;
      assert(r546_data(owned.get(),&len)[0]==99);
   });
   worker.join();assert(!h && source[0]==43);source[0]=42;
 }
 Handle empty(r546_copy(nullptr,0),r546_free);assert(empty);
 size_t len=1; r546_data(empty.get(),&len);assert(len==0);
 empty.reset();r546_free(nullptr);
 std::cout<<"R546_RUST_CPP_OWNERSHIP=PASS JSI_RUNTIME=NOT_RUN\n";
}
