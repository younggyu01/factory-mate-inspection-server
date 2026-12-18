package com.hanium.smartglass.integration.lstm.client;

import com.hanium.smartglass.integration.lstm.dto.LstmHealthResponse;
import com.hanium.smartglass.integration.lstm.dto.LstmPredictResponse;
import org.springframework.core.io.Resource;

public interface LstmClient {

    LstmHealthResponse health();

    LstmPredictResponse predict(Resource experimentCsv);
}
