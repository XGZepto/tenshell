package dev.tenshell.typing

import java.nio.ByteBuffer

/** Chinese from the letters of its sounds: split into syllables, the last perhaps half typed, and the words those spell. */
class Pinyin(data: ByteBuffer) {
    class Pick(val text: String, val letters: Int)
    private val p = Packed(data); private val size = p.size(0) / 4 - 1

    private fun find(key: String): Int {
        val k = key.toByteArray(); var a = 0; var b = size
        while (a < b) { val m = (a + b) / 2; if (p.compare(1, m, k, false) < 0) a = m + 1 else b = m }
        return if (a < size && p.compare(1, a, k, false) == 0) a else -1
    }

    private fun splits(letters: String): List<List<String>> {
        val out = ArrayList<List<String>>()
        fun from(rest: String, so: List<String>) {
            if (out.size >= SPLITS * 4) return
            if (rest.isEmpty()) { out += so; return }
            var found = false
            for (n in minOf(6, rest.length) downTo 1) { val head = rest.take(n); if (head in SYLLABLES) { found = true; from(rest.drop(n), so + head) } }
            if ((!found || rest !in SYLLABLES) && rest.length <= 6 && SYLLABLES.any { it.startsWith(rest) }) out += so + rest
        }
        from(letters, emptyList()); return out.sortedBy { it.size }.take(SPLITS)
    }

    fun picks(typed: String): List<Pick> {
        class Found(val take: Int, val freq: Int, val pick: Pick)
        val seen = HashSet<String>(); val out = ArrayList<Found>()
        for (split in splits(typed.lowercase())) for (take in split.size downTo 1) {
            val used = split.take(take).sumOf { it.length }; val last = split[take - 1]; val head = split.take(take - 1).joinToString(" ")
            for (s in if (last in SYLLABLES) listOf(last) else SYLLABLES.filter { it.startsWith(last) }) {
                val k = find(if (head.isEmpty()) s else "$head $s"); if (k < 0) continue
                for (w in p.int(2, k) until minOf(p.int(2, k + 1), p.int(2, k) + MANY)) { val t = p.word(4, w); if (seen.add(t)) out += Found(take, p.int(5, w), Pick(t, used)) }
            }
        }
        return out.sortedWith(compareBy({ -it.pick.letters }, { -it.freq }, { it.take })).take(MANY).map { it.pick }
    }

    private companion object {
        const val SPLITS = 8; const val MANY = 60
        val SYLLABLES = LinkedHashSet(("a ai an ang ao ba bai ban bang bao bei ben beng bi bian biao bie bin bing bo bu ca cai can cang cao ce cen ceng cha chai chan chang chao che chen cheng chi chong chou chu chua chuai chuan chuang chui chun chuo ci cong cou cu cuan cui cun cuo da dai dan dang dao de dei den deng di dia " +
            "dian diao die ding diu dong dou du duan dui dun duo e ei en eng er fa fan fang fei fen feng fo fou fu ga gai gan gang gao ge gei gen geng gong gou gu gua guai guan guang gui gun guo ha hai han hang hao he hei hen heng hong hou hu hua huai huan huang hui hun huo ji jia jian jiang jiao jie jin jing jiong jiu " +
            "ju juan jue jun ka kai kan kang kao ke kei ken keng kong kou ku kua kuai kuan kuang kui kun kuo la lai lan lang lao le lei leng li lia lian liang liao lie lin ling liu lo long lou lu luan lun luo lv lve ma mai man mang mao me mei men meng mi mian miao mie min ming miu mo mou mu na nai nan nang nao ne nei nen " +
            "neng ni nian niang niao nie nin ning niu nong nou nu nuan nun nuo nv nve o ou pa pai pan pang pao pei pen peng pi pian piao pie pin ping po pou pu qi qia qian qiang qiao qie qin qing qiong qiu qu quan que qun ran rang rao re ren reng ri rong rou ru rua ruan rui run ruo sa sai san sang sao se sen seng sha " +
            "shai shan shang shao she shei shen sheng shi shou shu shua shuai shuan shuang shui shun shuo si song sou su suan sui sun suo ta tai tan tang tao te teng ti tian tiao tie ting tong tou tu tuan tui tun tuo wa wai wan wang wei wen weng wo wu xi xia xian xiang xiao xie xin xing xiong xiu xu xuan xue xun ya yan " +
            "yang yao ye yi yin ying yo yong you yu yuan yue yun za zai zan zang zao ze zei zen zeng zha zhai zhan zhang zhao zhe zhei zhen zheng zhi zhong zhou zhu zhua zhuai zhuan zhuang zhui zhun zhuo zi zong zou zu zuan zui zun zuo").split(" "))
    }
}
