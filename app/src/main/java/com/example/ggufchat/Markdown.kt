package com.example.ggufchat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
private val fence = Regex("\\u0060\\u0060\\u0060(\\w*)\\n?([\\s\\S]*?)(\\u0060\\u0060\\u0060|\\z)")
private val inlineRe = Regex("\\*\\*(.+?)\\*\\*|\\u0060([^\\u0060]+)\\u0060")
private val listRe = Regex("^\\s*([-*]|\\d+\\.)\\s+(.*)")
@Composable
fun Markdown(text:String,pal:Pal) {
 val parts=remember(text){val out=ArrayList<Triple<Boolean,String,String>>();var last=0
  for(m in fence.findAll(text)){if(m.range.first>last)out+=Triple(false,"",text.substring(last,m.range.first));out+=Triple(true,m.groupValues[1],m.groupValues[2].trimEnd('\n'));last=m.range.last+1}
  if(last<text.length)out+=Triple(false,"",text.substring(last));out}
 Column(Modifier.fillMaxWidth()){parts.forEach{(isCode,lang,body)->if(isCode)CodeBlock(lang,body)else Prose(body,pal)}}
}
private fun inline(s:String,pal:Pal)=buildAnnotatedString{
 var i=0;for(m in inlineRe.findAll(s)){append(s.substring(i,m.range.first))
  if(m.groups[1]!=null)withStyle(SpanStyle(fontWeight=FontWeight.Bold)){append(m.groupValues[1])}
  else withStyle(SpanStyle(fontFamily=FontFamily.Monospace,background=pal.user)){append(m.groupValues[2])};i=m.range.last+1}
 append(s.substring(i))
}
@Composable
private fun Prose(t:String,pal:Pal){t.trim('\n').split("\n").forEach{raw->val line=raw.trimEnd();val list=listRe.find(line)
 when{line.isBlank()->Spacer(Modifier.height(8.dp))
 line.startsWith("#")->Text(inline(line.trimStart('#').trim(),pal),color=pal.ink,fontFamily=FontFamily.Serif,fontWeight=FontWeight.SemiBold,fontSize=19.sp,modifier=Modifier.padding(top=6.dp))
 list!=null->{val marker=if(list.groupValues[1][0].isDigit())list.groupValues[1] else "•";Row(Modifier.padding(start=6.dp)){
 Text(marker,color=pal.mute,fontFamily=FontFamily.Serif,fontSize=16.5.sp,modifier=Modifier.width(24.dp))
 Text(inline(list.groupValues[2],pal),color=pal.ink,fontFamily=FontFamily.Serif,fontSize=16.5.sp,lineHeight=25.sp)}}
 else->Text(inline(line,pal),color=pal.ink,fontFamily=FontFamily.Serif,fontSize=16.5.sp,lineHeight=25.sp)}}}
@Composable
private fun CodeBlock(lang:String,body:String){val clip=LocalClipboardManager.current
 Column(Modifier.fillMaxWidth().padding(vertical=8.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF1F1E1A))){
 Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
 Text(lang.ifBlank{"code"},color=Color(0xFFA8A597),fontSize=12.sp,modifier=Modifier.weight(1f))
 Text("Copy",color=Color(0xFFA8A597),fontSize=12.sp,modifier=Modifier.clickable{clip.setText(AnnotatedString(body))}.padding(4.dp))}
 Text(body,color=Color(0xFFE8E6DC),fontFamily=FontFamily.Monospace,fontSize=13.sp,lineHeight=19.sp,modifier=Modifier.horizontalScroll(rememberScrollState()).padding(start=12.dp,end=12.dp,bottom=12.dp))}}
