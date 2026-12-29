package dev.nksv.omp

internal sealed interface DocBlock {
 data class Paragraph(val text:String,val heading:Boolean=false):DocBlock
 data class Table(val rows:List<List<String>>):DocBlock
}
