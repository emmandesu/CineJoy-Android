package pk.cinejoy.app;

/** One successful first render per Activity. Stale documents cannot dismiss its cover. */
final class StartupGate {
    private int generation, consecutive;
    private boolean complete, ready, pendingFrame, failed;
    int begin(){generation++;consecutive=0;ready=false;pendingFrame=false;failed=false;return generation;}
    boolean current(int value){return value==generation&&!failed;}
    boolean complete(){return complete;}
    boolean useDownloads(boolean connected, boolean unavailable) {
        return !connected || (!complete && unavailable);
    }
    boolean ready(){return ready;}
    boolean waitingForFrame(){return pendingFrame;}
    boolean sample(int value,boolean usable){
        if(!current(value)||ready||pendingFrame)return false;
        consecutive=usable?consecutive+1:0;
        if(consecutive<2)return false;
        pendingFrame=true;return true;
    }
    boolean rendered(int value){
        if(!current(value)||!pendingFrame||ready)return false;
        pendingFrame=false;ready=true;complete=true;return true;
    }
    void fail(){failed=true;pendingFrame=false;consecutive=0;ready=false;}
}
