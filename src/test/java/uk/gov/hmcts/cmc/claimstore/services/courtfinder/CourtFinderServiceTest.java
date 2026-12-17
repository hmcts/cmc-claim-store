package uk.gov.hmcts.cmc.claimstore.services.courtfinder;

import com.google.common.collect.ImmutableList;
import feign.FeignException;
import feign.Request;
import feign.RequestTemplate;
import feign.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.cmc.claimstore.controllers.CourtFinderController;
import uk.gov.hmcts.cmc.claimstore.models.courtfinder.AreaOfLaw;
import uk.gov.hmcts.cmc.claimstore.models.courtfinder.Court;
import uk.gov.hmcts.cmc.claimstore.models.factapi.courtfinder.search.name.SearchCourtByNameResponse;
import uk.gov.hmcts.cmc.claimstore.models.factapi.courtfinder.search.postcode.CourtDetails;
import uk.gov.hmcts.cmc.claimstore.models.factapi.courtfinder.search.slug.SearchCourtBySlugResponse;
import uk.gov.hmcts.cmc.claimstore.requests.courtfinder.CourtFinderApi;
import uk.gov.hmcts.cmc.claimstore.test.utils.DataFactory;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class CourtFinderServiceTest {

    private static final String SEARCH_BY_SLUG_NEWCASTLE_RESPONSE = "factapi/courtfinder/search/response/slug/SEARCH_BY_SLUG_NEWCASTLE.json";
    private static final String SEARCH_BY_POSTCODE_NEWCASTLE_RESPONSE = "factapi/courtfinder/search/response/postcode/SEARCH_BY_POSTCODE_NEWCASTLE.json";
    private static final String COURT_NAME = "A Court Name";
    private final List<AreaOfLaw> moneyClaimAOEList = Collections
        .singletonList(AreaOfLaw.builder().name(CourtFinderService.MONEY_CLAIM_AOL).build());
    private final Court courtWithMoneyClaimAOE = Court.builder().name("Court A").areasOfLaw(moneyClaimAOEList).build();
    private final Court courtWithoutMoneyClaimAOE = Court.builder().name("Court B").areasOfLaw(emptyList()).build();
    private CourtFinderController courtFinderController;

    @Mock
    private CourtFinderApi courtFinderApi;

    @Mock
    private CourtFinderService courtFinderService;

    private FeignException createFeignException() {
        Map<String, Collection<String>> headers = new HashMap<>();
        Request request = Request.create(
            Request.HttpMethod.GET,
            "/test",
            headers,
            Request.Body.empty(),
            new RequestTemplate()
        );
        Response response = Response.builder()
            .status(500)
            .reason("failure")
            .request(request)
            .headers(headers)
            .body(new byte[0])
            .build();
        return FeignException.errorStatus("method", response);
    }

    @BeforeEach
    public void setup() {
        courtFinderController = new CourtFinderController(courtFinderService);
    }

    @Test
    public void shouldFilterCourtsWithoutMoneyClaimAOE() {
        when(courtFinderService.getCourtsByName(COURT_NAME))
            .thenReturn(ImmutableList.of(courtWithMoneyClaimAOE, courtWithoutMoneyClaimAOE));

        List<Court> output = courtFinderController.searchByName(COURT_NAME);

        assertThat(output.size()).isEqualTo(2);
        assertThat(output.get(0)).isEqualTo(courtWithMoneyClaimAOE);
    }

    @Test
    public void shouldGetNoCourtsByName() {
        when(courtFinderApi.findMoneyClaimCourtByName(COURT_NAME)).thenReturn(List.of());

        assertThat(new CourtFinderService(courtFinderApi).getCourtsByName(COURT_NAME)).isEmpty();
        verify(courtFinderApi, never()).getCourtDetailsFromNameSlug(anyString());
    }

    @Test
    public void shouldReturnOnlyMoneyClaimCourtsInSearchOrder() {
        CourtFinderService service = new CourtFinderService(courtFinderApi);
        when(courtFinderApi.findMoneyClaimCourtByName(COURT_NAME))
            .thenReturn(List.of(
                SearchCourtByNameResponse.builder().slug("centre").serviceCentre(true).build(),
                SearchCourtByNameResponse.builder().name(COURT_NAME).slug("example-court").build(),
                SearchCourtByNameResponse.builder().slug("other").build(),
                SearchCourtByNameResponse.builder().name("Court B").slug("court-b").build()));
        when(courtFinderApi.getCourtDetailsFromNameSlug("other"))
            .thenReturn(SearchCourtBySlugResponse.builder().areasOfLaw(emptyList()).build());
        when(courtFinderApi.getCourtDetailsFromNameSlug("court-b"))
            .thenReturn(SearchCourtBySlugResponse.builder().areasOfLaw(moneyClaimAOEList).build());
        when(courtFinderApi.getCourtDetailsFromNameSlug("example-court"))
            .thenReturn(SearchCourtBySlugResponse.builder().name(COURT_NAME).slug("example-court")
                .areasOfLaw(moneyClaimAOEList).build());

        List<Court> courts = service.getCourtsByName(COURT_NAME);

        assertThat(courts).extracting(Court::getSlug).containsExactly("example-court", "court-b");
        assertThat(courts.getFirst().getName()).isEqualTo(COURT_NAME);
        verify(courtFinderApi, never()).getCourtDetailsFromNameSlug("centre");
    }

    @Test
    public void shouldReturnEmptyListWhenPostcodeLookupFailsGracefully() {
        CourtFinderService service = new CourtFinderService(courtFinderApi);
        when(courtFinderApi.findMoneyClaimCourtByPostcode("NE1"))
            .thenThrow(createFeignException());

        List<Court> courts = service.getCourtDetailsListFromPostcode("NE1");

        assertThat(courts).isEmpty();
        verify(courtFinderApi, never()).getCourtDetailsFromNameSlug(anyString());
    }

    @Test
    public void shouldReturnSlugOnlyWhenCourtDetailsLookupFails() {
        CourtFinderService service = new CourtFinderService(courtFinderApi);
        List<CourtDetails> searchResponse =
            DataFactory.createSearchCourtByPostcodeResponseFromJson(SEARCH_BY_POSTCODE_NEWCASTLE_RESPONSE);
        String expectedSlug = searchResponse.get(0).getSlug();

        when(courtFinderApi.findMoneyClaimCourtByPostcode("NE1"))
            .thenReturn(searchResponse);
        when(courtFinderApi.getCourtDetailsFromNameSlug(expectedSlug))
            .thenThrow(createFeignException());

        List<Court> courts = service.getCourtDetailsListFromPostcode("NE1");

        assertThat(courts).hasSize(1);
        Court fallbackCourt = courts.get(0);
        assertThat(fallbackCourt.getSlug()).isEqualTo(expectedSlug);
        assertThat(fallbackCourt.getName()).isNull();
    }

}
