/* Real guest POSIX shared-memory and named semaphore test, no network. */
#include <fcntl.h>
#include <semaphore.h>
#include <stdio.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
int main(void) {
    char name[64], semname[64];
    snprintf(name,sizeof(name),"/r540-shm-%ld",(long)getpid());
    snprintf(semname,sizeof(semname),"/r540-sem-%ld",(long)getpid());
    int fd=shm_open(name,O_CREAT|O_EXCL|O_RDWR,0600);
    if(fd<0){perror("shm_open");return 1;}
    int ok=0;
    if(ftruncate(fd,4096)!=0){perror("ftruncate");goto out;}
    char *p=mmap(NULL,4096,PROT_READ|PROT_WRITE,MAP_SHARED,fd,0);
    if(p==MAP_FAILED){perror("mmap");goto out;}
    p[0]=42; ok=(p[0]==42); munmap(p,4096);
    sem_t *s=sem_open(semname,O_CREAT|O_EXCL,0600,1);
    if(s==SEM_FAILED){perror("sem_open");ok=0;goto out;}
    if(sem_wait(s)!=0||sem_post(s)!=0)ok=0;
    sem_close(s); sem_unlink(semname);
out:
    close(fd); shm_unlink(name);
    if(!ok)return 1;
    puts("R540_POSIX_SHM=PASS");return 0;
}
