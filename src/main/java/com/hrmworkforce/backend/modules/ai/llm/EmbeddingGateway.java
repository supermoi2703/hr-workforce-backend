package com.hrmworkforce.backend.modules.ai.llm;

import java.util.List;

/** Cổng tính vector ý nghĩa (embedding) của văn bản. Giống {@link ChatGateway}: không lộ nhà cung cấp. */
public interface EmbeddingGateway {

    boolean available();

    /** Tên mô hình. Vector của hai mô hình khác nhau không so sánh được với nhau. */
    String modelName();

    /**
     * Vector theo đúng thứ tự văn bản đầu vào.
     *
     * @throws com.hrmworkforce.backend.common.exception.BusinessException như {@link ChatGateway#completeJson}
     */
    List<float[]> embed(List<String> texts);
}
