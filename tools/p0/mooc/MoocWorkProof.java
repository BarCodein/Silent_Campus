import com.microsoft.playwright.Page;
import org.quietcampus.app.MoocStudyTrial;
import org.quietcampus.desktop.StudyAssistant;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Explicit local review of the three authorized image prompts. No browser survives to the review. */
final class MoocWorkProof {
    static List<byte[]> inspect(Page page) {
        var fields = (List<?>)page.evaluate("""
                () => {
                  const shown=n=>n.getClientRects().length && getComputedStyle(n).visibility==='visible';
                  const all=s=>[...document.querySelectorAll(s)].filter(shown);
                  const qs=all('.j-richTxt'), es=all('[contenteditable=true]');
                  return es.map((e,i)=>{
                    let b=e.parentElement;
                    while(b && !qs.some(n=>b.contains(n))) b=b.parentElement;
                    let a=e.parentElement;
                    while(a && !a.innerText.trim() && a!==b) a=a.parentElement;
                    const local=a?.innerText||'';
                    const cs=getComputedStyle(e), rect=e.getBoundingClientRect();
                    const p=e.parentElement;
                    return {field:i+1, item:qs.findIndex(n=>b?.contains(n))+1, group:qs.filter(n=>b?.contains(n)).length,
                      groupedEditors:es.filter(n=>b?.contains(n)).length, sameParent:es.filter(n=>p.contains(n)).length,
                      answer:/答案|作答|回答|答题/.test(local),note:/备注|说明|描述|评论|评语/.test(local),
                      math:/公式/.test(local), text:/输入|正文/.test(local),placeholder:e.hasAttribute('placeholder'),
                      hasClass:!!e.className, editHint:/edit/i.test(e.className), attrRole:e.getAttribute('role')==='textbox',
                      paste:/paste|clip|copy/i.test(e.className+' '+p.className),
                      abs:cs.position==='absolute', offscreen:rect.x<0||rect.y<0, width:Math.round(rect.width),
                      height:Math.round(rect.height), opacity:cs.opacity==='0', pointer:cs.pointerEvents==='none',
                      transparent:getComputedStyle(p).opacity==='0',before:e===es[0]||e===es[2]||e===es[4]};
                  });
                }
                """);
        for (var f: fields) {
            var info=new StringBuilder("WORK_PAIR");
            for (var prop:((Map<?,?>)f).entrySet()) {
                if (!(prop.getValue() instanceof Boolean || prop.getValue() instanceof Number)
                        || !prop.getKey().toString().matches("[a-zA-Z]+")) throw new IllegalStateException();
                info.append(" ").append(prop.getKey()).append("=").append(prop.getValue());
            }
            System.out.println(info);
        }
        return MoocImageSurvey.images(page);
    }

    private static JTextArea area(String text) {
        var field = new JTextArea(text);
        field.setFont(new Font("Microsoft YaHei",Font.PLAIN,16));
        field.setLineWrap(true);
        field.setWrapStyleWord(true);
        field.setMargin(new Insets(12,12,12,12));
        field.setCaretPosition(0);
        return field;
    }

    static String tidy(String value) {
        return value.replaceAll("[\\u200B-\\u200F\\u2060\\uFEFF]","")
                .replaceAll("(?<=[\\p{IsHan}，。；、？])\\h+(?=[\\p{IsHan}，。；、？])","").strip();
    }

    static void review(List<ImageIcon> images, List<String> text, CompletableFuture<List<String>> done) {
        var frame = new JFrame("QuietCampus  ·  第五周作业  /  本机校对");
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) { done.complete(List.of()); }
        });
        var main=new JPanel(new BorderLayout(10,12));
        main.setBorder(BorderFactory.createEmptyBorder(16,20,16,20));
        var heading = new JLabel("按原图校正题干和公式，必要时用文字描述图示。只勾选核对完的题。");
        heading.setFont(new Font("Microsoft YaHei",Font.BOLD,16));
        main.add(heading,BorderLayout.NORTH);
        var tabs=new JTabbedPane();
        var values=new ArrayList<JTextArea>();
        var checked=new ArrayList<JCheckBox>();
        var send=new JButton("试答勾选题");
        send.setEnabled(false);
        for(int i=0; i<3; i++) {
            var left=new JLabel(images.get(i));
            left.setVerticalAlignment(SwingConstants.TOP);
            var value=area(tidy(text.get(i)));
            var choice=new JCheckBox("本题文字准确，已去除个人资料，仅发送上述文字给 DeepSeek");
            choice.addItemListener(e->send.setEnabled(checked.stream().anyMatch(JCheckBox::isSelected)));
            value.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
                private void reset(){choice.setSelected(false);}
                public void insertUpdate(javax.swing.event.DocumentEvent e){reset();}
                public void removeUpdate(javax.swing.event.DocumentEvent e){reset();}
                public void changedUpdate(javax.swing.event.DocumentEvent e){reset();}
            });
            var panel=new JPanel(new BorderLayout(6,8));
            var split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,new JScrollPane(left),new JScrollPane(value));
            split.setResizeWeight(0.54);
            split.setDividerLocation(0.54);
            panel.add(split);
            panel.add(choice,BorderLayout.SOUTH);
            tabs.addTab("  第 "+(i+1)+" 题  ",panel);
            values.add(value);
            checked.add(choice);
        }
        tabs.setSelectedIndex(2);
        main.add(tabs);
        var bottom=new JPanel(new FlowLayout(FlowLayout.RIGHT,12,0));
        bottom.add(new JLabel("原图仅留内存。仅试答和本机预览，不会回填真实网页或提交。"));
        var close=new JButton("取消");
        close.addActionListener(e->frame.dispose());
        send.addActionListener(e->{
            var result=new ArrayList<String>();
            for(int i=0;i<3;i++) {
                String value=values.get(i).getText().strip();
                String problem=MoocStudyTrial.problem(value);
                if (checked.get(i).isSelected() && !problem.isEmpty()) {
                    tabs.setSelectedIndex(i);
                    JOptionPane.showMessageDialog(frame,problem,"仅本机检查，尚未发送",JOptionPane.WARNING_MESSAGE);
                    return;
                }
                result.add(checked.get(i).isSelected()?value:"");
            }
            done.complete(List.copyOf(result));
            frame.dispose();
        });
        bottom.add(close);
        bottom.add(send);
        main.add(bottom,BorderLayout.SOUTH);
        frame.setContentPane(main);
        var screen=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        frame.setSize(Math.min(1240,screen.width-50),Math.min(690,screen.height-55));
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        frame.toFront();
        var limit=new Timer(14*60*1000,e->frame.dispose());
        limit.setRepeats(false);
        limit.start();
        done.whenComplete((result,err)->SwingUtilities.invokeLater(limit::stop));
        System.out.println("WORK_REVIEW_READY images=3 browserClosed=true");
    }

    private static void drafts(List<String> answers, List<String> prompts) {
        var dialog = new JDialog((Frame)null, "QuietCampus  ·  本机试答结果  /  未提交",true);
        var tabs=new JTabbedPane();
        for(int i=0;i<3;i++) {
            var field=area(answers.get(i));
            field.setEditable(false);
            tabs.addTab(" 第 "+(i+1)+" 题 ",new JScrollPane(field));
        }
        for(int i=0;i<3;i++) if(!prompts.get(i).isBlank()) { tabs.setSelectedIndex(i); break; }
        dialog.add(tabs);
        var close=new JButton("关闭并清除本次预览");
        close.addActionListener(e->dialog.dispose());
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.add(close,BorderLayout.SOUTH);
        dialog.setSize(760,510);
        dialog.setLocationRelativeTo(null);
        var timer=new Timer(6*60*1000,e->dialog.dispose());
        timer.setRepeats(false);
        timer.start();
        dialog.setVisible(true);
        timer.stop();
    }

    public static void main(String[] args) {
        ImageIO.setUseCache(false);
        var bytes=new ArrayList<byte[]>();
        String stage="open";
        try {
            if (args.length!=1 || !args[0].equals("LocalReview")) throw new IllegalArgumentException();
            bytes.addAll(MoocQuizMetadata.withFifthWeekWork(MoocWorkProof::inspect));
            stage="recognize";
            List<String> text=LocalExerciseOcr.recognize(bytes);
            var icons=new ArrayList<ImageIcon>();
            for (var data:bytes) icons.add(new ImageIcon(ImageIO.read(new ByteArrayInputStream(data))));
            stage="review";
            var result=new CompletableFuture<List<String>>();
            SwingUtilities.invokeAndWait(()->review(icons,text,result));
            var values=result.get(15,TimeUnit.MINUTES);
            if(values.isEmpty()) {System.out.println("WORK_REVIEW_CANCELLED");return;}
            stage="model";
            var outputs=new ArrayList<String>();
            var slots=new ArrayList<String>();
            int good=0;
            for (String value:values) {
                slots.add("");
                if (value.isEmpty()) {outputs.add("未勾选，未发送。");continue;}
                try {
                    var answer=new MoocStudyTrial().fifthWeek(value);
                    if (answer.isPresent()) { good++; slots.set(slots.size()-1,answer.get().body()); }
                    outputs.add(answer.map(r->r.body()).orElse("模型提示材料不完整，本题暂不使用。"));
                } catch(StudyAssistant.Failure issue) {
                    System.out.println("WORK_REVIEW_ISSUE reason="+issue.reason());
                    outputs.add(issue.getMessage());
                } catch(IllegalArgumentException invalid) {
                    outputs.add("题干含个人标记、链接或缺少图示说明，未发送。");
                }
            }
            System.out.printf("WORK_TRIAL approved=%d drafts=%d writes=0%n",values.stream().filter(s->!s.isEmpty()).count(),good);
            if (good>0) {
                stage="mirror";
                try {
                    int read=MoocWorkEditorChecks.replayOffline(slots);
                    System.out.println("WORK_OFFLINE readBack="+read+" expected="+good+" platformWrites=0");
                } catch(RuntimeException invalid) { System.out.println("WORK_OFFLINE stopped=true"); }
            }
            stage="show";
            SwingUtilities.invokeAndWait(()->drafts(outputs,values));
        } catch(Exception failure) {
            String message=String.valueOf(failure.getMessage());
            var code=java.util.regex.Pattern.compile("net::ERR_[A-Z_]{1,45}").matcher(message);
            if(code.find()) System.err.println("SITE_CONNECT "+code.group());
            System.err.printf("DIAGNOSTIC timeout=%b navigation=%b startup=%b network=%b closed=%b%n",
                    message.contains("Timeout"),message.contains("navigat"),message.contains("launch"),
                    message.contains("net::ERR"),message.contains("closed"));
            System.err.println("WORK_PROOF_STOP stage="+stage+" type="+failure.getClass().getSimpleName());
            System.exit(1);
        } finally {for (var image:bytes) Arrays.fill(image,(byte)0);}
    }
}
