package org.quietcampus.mooc;

import com.microsoft.playwright.Page;
import org.quietcampus.api.InputFailure;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static org.quietcampus.mooc.MoocConnector.Signal;
import static org.quietcampus.mooc.MoocConnector.require;

/** The official personal center compares its owner with the current user.
 * A matching visible nickname also has to be unique. Only the local label
 * leaves the page, never the numeric identifier or the session object. */
final class MoocIdentity {
    private MoocIdentity() {}

    static String read(Page page, boolean center, Optional<String> expected, Consumer<Signal> diagnostics)
            throws InputFailure {
        var result = (List<?>) page.evaluate("""
                async center => {
                    const user = window.webUser;
                    const id = user?.id, name = user?.nickName;
                    if (location.origin !== 'https://www.icourse163.org' ||
                        !(typeof id === 'string' || Number.isSafeInteger(id)) ||
                        !/^[1-9][0-9]{0,23}$/.test(String(id)) ||
                        typeof name !== 'string' || !name.trim() || name !== name.trim() || name.length > 200)
                        return [0];
                    if (center && (location.pathname !== '/home.htm' || location.search !== '?userId=' + id))
                        return [-1];
                    const visible = e => e.checkVisibility({visibilityProperty:true, opacityProperty:true})
                        && e.getClientRects().length && !e.closest('[hidden],[aria-hidden=true],article,form,' +
                            '[role=tabpanel],[role=log],[role=dialog],.j-nickname');
                    const named = [...document.querySelectorAll('a,span,div,p,h1,h2,h3,strong,b')]
                        .filter(e => !e.childElementCount && visible(e) && e.innerText.trim() === name);
                    const labels = [...document.querySelectorAll('.j-userName,.u-userInfo .name,' +
                        '.user-info .nickname,.m-personInfo .name,.u-navUser .name,[data-role=account-name]')]
                        .filter(visible);
                    if (labels.length > 1 || labels.some(e => e.innerText.trim() !== name)) return [2];
                    if (named.length !== 1) return [named.length];
                    const data = new TextEncoder().encode('mooc-account:' + id);
                    const digest = new Uint8Array(await crypto.subtle.digest('SHA-256', data));
                    const tag = [...digest.slice(0, 16)].map(n => n.toString(16).padStart(2,'0')).join('');
                    if (window.webUser?.id !== id || window.webUser?.nickName !== name ||
                        !named[0].isConnected || !visible(named[0]) || named[0].innerText.trim() !== name ||
                        (center && (location.pathname !== '/home.htm' || location.search !== '?userId=' + id)))
                        return [-1];
                    return [1, name + ' · ' + tag];
                }
                """, center);
        int count = ((Number) result.getFirst()).intValue();
        if (count != 1) {
            diagnostics.accept(count == 0 ? Signal.IDENTITY_MISSING : Signal.IDENTITY_AMBIGUOUS);
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
        String value = (String) result.get(1);
        require(expected.orElse(value).equals(value));
        return value;
    }
}
