package dev.nksv.omp

import java.util.Locale

// Decimal units agree with the advertised download size. Keep the arithmetic
// on byte counts, never infer throughput from the rounded installation percent.
internal val Setup.transferring get()=active&&bytesTotal>0L&&bytesDone<bytesTotal
internal fun Setup.transferLabel(compact:Boolean=false):String{
 if(!transferring)return ""
 val mb=bi("МБ","MB")
 val left=(bytesTotal-bytesDone).coerceAtLeast(0)
 val parts=mutableListOf<String>()
 if(!compact)parts+="${bytesDone/1_000_000} / ${bytesTotal/1_000_000} $mb"
 if(bytesPerSecond>0){
  val kb=bi("КБ/с","kB/s")
  val rate=if(bytesPerSecond<1_000_000L)"${(bytesPerSecond/1000).coerceAtLeast(1)} $kb"
   else String.format(if(Language.english)Locale.US else Locale.forLanguageTag("ru"),"%.1f",bytesPerSecond/1_000_000.0)+" "+bi("МБ/с","MB/s")
  parts+=rate
  val seconds=(left-1)/bytesPerSecond+1
  val eta=when{
   seconds<60->"$seconds "+bi("с","s")
   seconds<3600->"${(seconds+59)/60} "+bi("мин","min")
   else->"${seconds/3600} "+bi("ч","h")+" ${seconds%3600/60} "+bi("мин","min")
  }
  parts+="≈ $eta"
 }
 return parts.joinToString(" · ")
}
