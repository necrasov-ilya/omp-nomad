package dev.nksv.omp

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// Encrypt the small set as a unit: an index in plaintext preferences would
// leak relay addresses and device names, and could drift from the key store.
internal class BridgeDevices(private val read:(String)->String,private val write:(String,String)->Unit){
 constructor(vm:Pocket):this(vm.vault::read,vm.vault::write)

 private val key="bridge.devices.v1"
 private fun load()=read(key).lineSequence().filter{it.isNotEmpty()}.map{
  BridgePair.parse(it)?:throw BridgeFailure("storage")
 }.distinctBy{it.id}.toList()
 var all by mutableStateOf(try{load()}catch(_:Exception){emptyList()})
  private set

 @Synchronized private fun change(update:(List<BridgePair>)->List<BridgePair>){
  try{
   // Retry a failed initial read before writing. Never replace an inaccessible
   // encrypted list with an empty list if the keystore is temporarily locked.
   val next=update(load())
   write(key,next.joinToString("\n"){it.forVault()})
   all=next
  }catch(_:Exception){throw BridgeFailure("storage")}
 }
 fun save(pair:BridgePair)=change{pairs->listOf(pair)+pairs.filterNot{it.id==pair.id}}
 fun remove(id:String)=change{pairs->pairs.filterNot{it.id==id}}
}
