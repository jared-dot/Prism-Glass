package com.prism.desktop

import java.net.URLDecoder
import java.security.MessageDigest

internal object GoogleCallback {
    fun code(query:String?,expected:String):String? {
        if(query==null||query.length>8192)return null
        val values=linkedMapOf<String,String>()
        for(part in query.split('&')) {
            val at=part.indexOf('=');if(at<1)return null
            val k=runCatching{URLDecoder.decode(part.substring(0,at),"UTF-8")}.getOrNull() ?: return null;val v=runCatching{URLDecoder.decode(part.substring(at+1),"UTF-8")}.getOrNull() ?: return null
            if(values.put(k,v)!=null)return null
        }
        if(!MessageDigest.isEqual(values["state"].orEmpty().toByteArray(),expected.toByteArray()))return null
        if("error" in values)return null
        return values["code"]?.takeIf{it.length in 1..4096}
    }
}
