package org.quietcampus.core.material;

import java.util.ArrayList;
import java.util.List;

/**
 * The visible stem and ordered option text together with their rendered Markdown results.
 * The content strings must be the corresponding {@code QuizReview.questions()} values; this
 * object deliberately carries no platform question or option identifier.
 */
public record QuestionMaterial(String prompt, List<String> options,
                               MaterialMarkdown.Result stem,
                               List<MaterialMarkdown.Result> optionMaterials) {
    public QuestionMaterial {
        if (prompt == null || options == null || stem == null || optionMaterials == null) {
            throw new IllegalArgumentException("Invalid question material");
        }
        var copiedOptions = new ArrayList<String>(options.size());
        for (var option : options) {
            if (option == null) throw new IllegalArgumentException("Invalid question material");
            copiedOptions.add(option);
        }
        var copiedMaterials = new ArrayList<MaterialMarkdown.Result>(optionMaterials.size());
        for (var material : optionMaterials) {
            if (material == null) throw new IllegalArgumentException("Invalid question material");
            copiedMaterials.add(material);
        }
        options = List.copyOf(copiedOptions);
        optionMaterials = List.copyOf(copiedMaterials);
        if (options.size() != optionMaterials.size()) throw new IllegalArgumentException("Invalid question material");
    }

    /** True when the stem or any option needs local human review. */
    public boolean requiresReview() {
        return stem.requiresReview()
                || optionMaterials.stream().anyMatch(MaterialMarkdown.Result::requiresReview);
    }

    @Override
    public String toString() {
        return "QuestionMaterial[options=" + options.size() + ",requiresReview=" + requiresReview() + "]";
    }
}
