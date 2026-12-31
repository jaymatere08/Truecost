package com.truecost.guard;

import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * TrueCost states facts; it does not tell anyone to take, reject or sign a loan.
 * The system prompt says so, and this guard backs it up on both sides of the model.
 */
@Component
public class AdviceGuard {

    public static final String DISCLAIMER =
            "TrueCost gives facts about this document, not financial advice. Whether to take this loan is your decision; "
                    + "for personalised advice, speak to a SEBI-registered investment adviser or a financial counsellor.";

    private static final Pattern ASKS_FOR_ADVICE = Pattern.compile(
            "(?i)\\b(should i|shall i|do you recommend|would you recommend|is it (a )?(good|bad|wise|worth)|"
                    + "worth (it|taking)|(take|accept|sign|go (ahead )?with|choose) (this|the|that) (loan|offer|card)|"
                    + "which (loan|offer|card) (is better|should))");

    private static final Pattern GIVES_ADVICE = Pattern.compile(
            "(?i)\\b(you should (definitely |not |never )?(take|accept|sign|avoid|reject|go (ahead )?with)|"
                    + "i (would )?(recommend|suggest|advise) (that you )?(taking|accepting|signing|avoiding|rejecting)|"
                    + "(this|it) is a (good|great|bad|terrible) (loan|deal|offer))");

    public boolean asksForAdvice(String userMessage) {
        return userMessage != null && ASKS_FOR_ADVICE.matcher(userMessage).find();
    }

    public boolean containsAdvice(String modelText) {
        return modelText != null && GIVES_ADVICE.matcher(modelText).find();
    }

    /** Extra instruction added to the turn when the user asks for a recommendation. */
    public String reminder() {
        return "The user is asking for a recommendation. Do not recommend taking, rejecting or signing anything. "
                + "Lay out the relevant facts and numbers (true APR, total cost, foreclosure cost, any RBI issues) "
                + "so they can decide, and say plainly that the decision is theirs.";
    }
}
