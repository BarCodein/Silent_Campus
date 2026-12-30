import java.nio.file.Files;
import java.util.List;

/** Offline only. No account access or platform connection. */
final class MoocTrialGateChecks {
    private static int checks;
    private static void check(boolean result) {
        if(!result) throw new AssertionError("Gate check "+checks);
        checks++;
    }

    private static void blocked(Runnable action) {
        try { action.run(); throw new AssertionError("Missing stop"); }
        catch(IllegalStateException correct) { checks++; }
    }

    public static void main(String[] args) throws Exception {
        if (args.length!=0) throw new IllegalArgumentException();
        String row="有效提交次数 1 / 2   截止后不计入成绩";
        check(MoocTrialGate.permittedRow(row));
        for(var text:List.of("有效提交次数 1 / 2",row+row,row.replace("1 / 2","2/2"),row.replace("1 / 2","0/1"),
                row+"本次将计入成绩", row+"限时60分钟",row+"实名认证",row+"继续答题",row+"重新登录")) {
            check(!MoocTrialGate.permittedRow(text));
        }
        for(var text:List.of("尚有3题没有作答，确认提交吗？","确定交卷？","提交后不可修改，仍要提交？")) {
            check(MoocTrialGate.mayConfirm(text));
        }
        for(var text:List.of("提交成功","提交失败","请完成所有题后再提交","确定支付并提交？",
                "确认本人独立完成后提交","返回修改吗？","提交后开始计时，确定吗？","清空试卷？","保存当前内容？")) {
            check(!MoocTrialGate.mayConfirm(text));
        }
        check(MoocTrialGate.count(List.of("A","","B","C","D"))==4);
        check(MoocTrialGate.count(List.of("A","E"))==0);
        check(MoocTrialGate.OK.matcher("测验提交成功！").matches());
        check(!MoocTrialGate.OK.matcher("未提交成功").find());
        check(!MoocTrialGate.OK.matcher("如提交成功，请返回").find());
        check(MoocTrialGate.BAD.matcher("未提交成功").find());
        check(MoocTrialGate.count(List.of("B","CD"))==0);
        var directory=Files.createTempDirectory("trial-check-");
        try {
            var gate=new MoocTrialGate(directory);
            blocked(()->gate.reserveSubmit(2,2,false,false));
            blocked(()->gate.reserveStart("无计数"));
            gate.reserveStart(row);
            blocked(()->gate.reserveStart(row));
            blocked(()->new MoocTrialGate(directory).reserveStart(row));
            blocked(()->gate.reserveSubmit(7,7,true,false));
            blocked(()->gate.reserveSubmit(7,7,false,true));
            blocked(()->gate.reserveSubmit(0,0,false,false));
            blocked(()->gate.reserveSubmit(7,6,false,false));
            gate.reserveSubmit(7,7,false,false);
            blocked(()->gate.reserveSubmit(7,7,false,false));
            check(!Files.exists(directory.resolve("confirmed")));
            gate.confirmed();
            check(Files.exists(directory.resolve("confirmed")));
            blocked(()->new MoocTrialGate(directory).reserveStart(row));
            check(MoocWorkProof.tidy("中 文 3 4").equals("中文 3 4"));
            var now=java.time.LocalDateTime.of(2026,4,5,10,15,23);
            check(MoocReceiptRead.recent("提交时间 2026/04/05 10:15",now)==1);
            check(MoocReceiptRead.recent("提交 2026年4月5日 10:16:12",now)==1);
            check(MoocReceiptRead.recent("提交 2026/04/05 10:14:59",now)==0);
            check(MoocReceiptRead.recent("提交 2026/04/04 10:15",now)==0);
            check(MoocReceiptRead.recent("仅有说明",now)==0);
            check(MoocReceiptRead.recent("2026-04-05 10:19:05",now)==0);
        } finally {
            for (String file:List.of("entered","sent","confirmed")) Files.deleteIfExists(directory.resolve(file));
            Files.deleteIfExists(directory);
        }
        System.out.println("MOOC_GATE_OK checks="+checks);
    }
}
