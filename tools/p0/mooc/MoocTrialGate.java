import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.regex.Pattern;

/** Site-specific guard for a single user's expressly authorized, post-deadline experiment. */
final class MoocTrialGate {
    static final Pattern OPEN = Pattern.compile("^\\s*前往作答\\s*$");
    static final Pattern HAND_IN = Pattern.compile("^\\s*(?:提交(?:答案|答卷|试卷|测验|测试)?|交卷|提交并结束)\\s*$");
    static final Pattern YES = Pattern.compile("^\\s*(?:确认|确定|确认提交|确定提交|仍要提交|继续提交|提交|确认交卷|交卷|是)\\s*$");
    private static final Pattern EXTRA = Pattern.compile("充值|支付|付费|开启会员|开通会员|收费|购买|期末考试|正式考试|计时开始|开始计时|"
            + "将计入|会计入|将记入|会记入|计入最终成绩|替换原成绩|更新原成绩|覆盖(?:原有|此前|之前|上次|原|前次)(?:成绩|答卷|记录)|"
            + "登录失效|重新登录|实名认证|人脸识别|验证码|摄像头|签到");
    private static final Pattern CLAIM = Pattern.compile("本人|独立完成|独立作答|本人作答|无他人|承诺|学术诚信|诚信声明|我保证|已阅读并同意|声明并同意");
    static final Pattern OK = Pattern.compile("^(?:(?:本次|您的)?(?:测试|测验|答卷|试卷|答案))?(?:提交成功|已成功提交|已成功交卷|交卷成功)[!！。.]*$");
    static final Pattern BAD = Pattern.compile("未提交成功|没有提交成功|未交卷成功|提交失败|交卷失败|提交异常|网络异常|网络错误|提交超时|不能提交|无法提交|不允许提交|禁止提交|题目不完整|请(?:先)?完成(?:全部|所有)");
    private static final Pattern PARTIAL = Pattern.compile("未答|未完成|未作答|没有答|没有作答|尚未|没做|漏答|空题|未填|未做|没有做|未选择");
    private final Path directory;
    private boolean entered, submitted;

    MoocTrialGate(Path directory) { this.directory=directory; }

    static boolean permittedRow(String text) {
        String stripped=text.replaceAll("[\\s\\p{Z}]+","");
        var count=MoocRead.COUNT.matcher(stripped);
        return count.find() && Integer.parseInt(count.group(1)) > 0
                && Integer.parseInt(count.group(2))-Integer.parseInt(count.group(1))==1
                && !count.find() && stripped.matches("(?s).*(?:不计入|不计分|不算分|不记录成绩|不再计分|不影响成绩|不纳入).*")
                && !extra(stripped) && !stripped.matches("(?s).*(?:倒计时|计时中|限时\\d+分钟|正在读取|上次作答|继续答题|恢复草稿).*");
    }

    static boolean partial(String text) {return PARTIAL.matcher(text).find();}
    static boolean claim(String text) {return CLAIM.matcher(text).find();}
    static boolean extra(String text) {
        String filtered=text.replaceAll("不(?:会|再|将)?(?:计入|记入)(?:最终)?(?:成绩|总成绩|分数|总分)?","");
        return EXTRA.matcher(filtered).find();
    }

    static boolean mayConfirm(String text) {
        String compact=text.replaceAll("[\\s\\p{Z}]+","");
        return !compact.isBlank() && compact.length()<=660 && !extra(compact) && !claim(compact)
                && !BAD.matcher(compact).find() && !OK.matcher(compact).find()
                && !compact.matches("(?s).*(?:返回修改|取消提交|请勿提交|删除|清空|开通|重新开始|重新作答|重新答题|保存草稿|放弃|暂存).*(?:吗|？|\\?)$")
                && compact.matches("(?s).*(?:提交|交卷).*")
                && (partial(compact)||compact.matches("(?s).*(?:确定|确认|是否|继续|仍要|一旦|不可修改|无法修改|不可更改|不能更改).*"));
    }

    static int count(List<String> answers) {
        if (answers.isEmpty() || answers.size()>10 || answers.stream().anyMatch(s->!s.matches("[A-D]?"))) return 0;
        return (int)answers.stream().filter(a->!a.isEmpty()).count();
    }

    void reserveStart(String row) {
        if(entered || !permittedRow(row) || Files.exists(directory.resolve("sent"))) throw new IllegalStateException();
        reserve("entered");
        entered=true;
    }

    void reserveSubmit(int planned,int read,boolean statement,boolean danger) {
        if (!entered || submitted || planned<1 || planned>10 || planned!=read || statement || danger) {
            throw new IllegalStateException();
        }
        reserve("sent");
        submitted=true;
    }

    private void reserve(String marker) {
        try {
            Files.createDirectories(directory);
            if (Files.isSymbolicLink(directory)) throw new IllegalStateException();
            try (var file=FileChannel.open(directory.resolve(marker),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)) {
                file.force(true);
            }
        } catch(java.io.IOException failed) { throw new IllegalStateException("Not reserved"); }
    }

    void confirmed() {
        if (!submitted) throw new IllegalStateException();
        reserve("confirmed");
    }
}
