package com.prism.desktop
fun main() {
    var count=0
    for (w in listOf(420f,680f,900f,1280f,1920f,3840f)) for (e in 0..20) for (p in 0..20) {
        val s = DesktopWorkspacePolicy.geometry(w,264f,e/20f,320f,p/20f,0f)
        check(s.center>=1f && s.left>=0f && s.right>=0f)
        check(kotlin.math.abs(s.centerEnd+s.rightGap+s.right-w)<=1.01f)
        check(s.player==s.right); count++
    }
    val q=listOf("same","other","same","next","last")
    for(i in q.indices)for(from in q.indices)for(to in q.indices){
        val tagged=q.mapIndexed { j,s->"$j:$s" };val moved=DesktopQueuePolicy.move(tagged,i,from,to)
        check(moved.queue[moved.index]==tagged[i]);count++
    }
    for(i in q.indices)for(at in q.indices){val tagged=q.mapIndexed{j,s->"$j:$s"};val removed=DesktopQueuePolicy.removeUpcoming(tagged,i,at);check(removed.queue[removed.index]==tagged[i]);count++}
    check(DesktopQueuePolicy.shuffleUpcoming(q,1,kotlin.random.Random(42)).queue.take(2)==q.take(2));count++
    println("PASS: $count desktop workspace and queue cases")
}
