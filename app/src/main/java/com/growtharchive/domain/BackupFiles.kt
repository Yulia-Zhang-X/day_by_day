package com.growtharchive.domain

import java.io.*
import java.security.MessageDigest
import java.util.zip.*

data class BackupDigest(val bytes:Long,val sha256:String)
object BackupFiles {
    const val LIMIT=4L*1024*1024*1024
    const val ENTRY_LIMIT=256L*1024*1024
    const val COUNT_LIMIT=100000
    private val allowed=Regex("(?:manifest\\.json|preferences\\.json|tables/[a-z_]+\\.jsonl|media/(?:original|thumb)/[a-f0-9]{64}\\.[a-z0-9]{1,8})")
    fun safePath(name:String):Boolean=allowed.matches(name)
    fun digest(f:File):BackupDigest {val md=MessageDigest.getInstance("SHA-256");var n=0L;f.inputStream().use{it.copyDigest(md){k->n+=k}};return BackupDigest(n,hex(md.digest()))}
    private fun hex(bytes:ByteArray)=bytes.joinToString(""){"%02x".format(it.toInt() and 255)}
    private fun InputStream.copyDigest(md:MessageDigest,update:(Int)->Unit){val b=ByteArray(65536);while(true){val n=read(b);if(n<0)break;if(n==0)continue;update(n);md.update(b,0,n)}}
    fun extract(
        input: InputStream, dir: File, maxTotal: Long = LIMIT, maxEntry: Long = ENTRY_LIMIT,
        checkpoint: () -> Unit = {}
    ): Map<String, BackupDigest> {
        require(dir.isDirectory && dir.list().orEmpty().isEmpty())
        val archive = File.createTempFile("incoming-", ".zip", dir.parentFile)
        val result = linkedMapOf<String, BackupDigest>()
        var total = 0L
        val buffer = ByteArray(64 * 1024)
        fun requireSpace(bytes: Int) {
            require(dir.usableSpace > bytes + 8L * 1024 * 1024) { "存储空间不足" }
        }
        try {
            // ZipFile verifies the central directory, which a sequential reader can silently miss.
            input.use { source ->
                archive.outputStream().buffered().use { output ->
                    var packed = 0L
                    while (true) {
                        checkpoint()
                        val size = source.read(buffer)
                        if (size < 0) break
                        packed += size
                        require(packed <= LIMIT + 64L * 1024 * 1024) { "备份文件过大" }
                        requireSpace(size)
                        output.write(buffer, 0, size)
                    }
                }
            }
            ZipFile(archive).use { zip ->
                require(zip.size() <= COUNT_LIMIT) { "备份文件条目过多" }
                for (entry in zip.entries()) {
                    val name = entry.name
                    require(!entry.isDirectory && safePath(name) && name !in result) { "不安全或重复的备份条目" }
                    require(entry.size in 0..maxEntry && entry.size <= maxTotal - total) { "备份超出解压限制" }
                    val file = File(dir, name)
                    file.parentFile!!.mkdirs()
                    val digest = MessageDigest.getInstance("SHA-256")
                    val crc = CRC32()
                    var size = 0L
                    zip.getInputStream(entry).use { source ->
                        file.outputStream().use { output ->
                            while (true) {
                                checkpoint()
                                val count = source.read(buffer)
                                if (count < 0) break
                                size += count
                                total += count
                                require(size <= entry.size && total <= maxTotal) { "备份超出解压限制" }
                                requireSpace(count)
                                digest.update(buffer, 0, count)
                                crc.update(buffer, 0, count)
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                    require(size == entry.size && crc.value == entry.crc) { "备份条目损坏" }
                    result[name] = BackupDigest(size, hex(digest.digest()))
                }
            }
            require("manifest.json" in result) { "缺少备份清单" }
            return result
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        } finally {
            archive.delete()
        }
    }
    fun write(dir:File,output:OutputStream){ZipOutputStream(BufferedOutputStream(output)).use{zip->val files=dir.walkTopDown().filter{it.isFile}.toList();require(files.size<=COUNT_LIMIT&&files.sumOf{it.length()}<=LIMIT);files.forEach{f->val name=f.relativeTo(dir).invariantSeparatorsPath;require(safePath(name)&&f.length()<=ENTRY_LIMIT);zip.putNextEntry(ZipEntry(name));f.inputStream().use{it.copyTo(zip)};zip.closeEntry()}}}
    fun verify(expected:Map<String,BackupDigest>,actual:Map<String,BackupDigest>){require(expected==actual.filterKeys{it!="manifest.json"}){"备份文件大小或 SHA-256 不匹配"}}
}
