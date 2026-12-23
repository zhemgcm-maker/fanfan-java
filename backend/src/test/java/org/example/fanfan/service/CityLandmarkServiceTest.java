package org.example.fanfan.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.example.fanfan.mapper.CityLandmarkMapper;
import org.example.fanfan.pojo.CityLandmarkRow;
import org.junit.jupiter.api.Test;

class CityLandmarkServiceTest {

    @Test
    void shouldNormalizeCityAndReturnLandmarksInRepositoryOrder() {
        CityLandmarkMapper mapper = mock(CityLandmarkMapper.class);
        CityLandmarkRow row = new CityLandmarkRow();
        row.setId("baoding-east-station");
        row.setCity("baoding");
        row.setName("保定东站");
        row.setAddress("保定市");
        row.setAmapId("B01380PVNY");
        row.setLng(115.601563);
        row.setLat(38.864034);
        row.setSortOrder(2);
        when(mapper.findByCity("baoding")).thenReturn(List.of(row));

        CityLandmarkService service = new CityLandmarkService(mapper);
        Map<String, Object> response = service.list(" BAODING ");

        verify(mapper).findByCity("baoding");
        assertEquals("baoding", response.get("city"));
        assertEquals(1, response.get("count"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> landmarks =
                (List<Map<String, Object>>) response.get("landmarks");
        assertEquals("保定东站", landmarks.get(0).get("name"));
        assertEquals(115.601563, landmarks.get(0).get("lng"));
        assertEquals(38.864034, landmarks.get(0).get("lat"));
    }
}
