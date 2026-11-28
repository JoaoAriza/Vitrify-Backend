package com.joao.vitrify.showcase.publish;

import com.joao.vitrify.showcase.Showcase;
import org.springframework.stereotype.Component;

/** Preview local em /preview/{slug} (exige login). */
@Component
class LocalOnlyPublishTarget implements PublishTarget {

    @Override
    public String urlOf(Showcase showcase) {
        return "/preview/" + showcase.getSlug();
    }

    @Override
    public boolean isPublic() {
        return false;
    }
}
