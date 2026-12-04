package pk.cinejoy.app;

import java.io.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** Keep a blocked platform DNS call from permanently occupying the updater thread. */
final class BoundedLookup {
    private static final ThreadPoolExecutor POOL=new ThreadPoolExecutor(8,8,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(64),r->{Thread t=new Thread(r,"CineJoy-DNS");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
    static <T>T run(Callable<T> task,BooleanSupplier cancelled,long timeoutMs)throws Exception{
        Future<T> future;
        try{future=POOL.submit(task);}catch(RejectedExecutionException e){throw new IOException("DNS workers are still finishing earlier lookups",e);}
        long end=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        try{
            for(;;){
                if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("DNS lookup cancelled");
                long left=end-System.nanoTime();if(left<=0)throw new SocketTimeoutExceptionForLookup();
                try{return future.get(Math.min(left,TimeUnit.MILLISECONDS.toNanos(100)),TimeUnit.NANOSECONDS);}
                catch(TimeoutException waiting){}
                catch(ExecutionException e){Throwable cause=e.getCause();if(cause instanceof Exception)throw (Exception)cause;throw new IOException("DNS lookup failed",cause);}
            }
        }finally{future.cancel(true);POOL.purge();}
    }
    private static final class SocketTimeoutExceptionForLookup extends java.net.SocketTimeoutException {SocketTimeoutExceptionForLookup(){super("DNS lookup timed out after its deadline");}}
}
