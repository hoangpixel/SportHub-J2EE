import {getSports} from './sportService';import axiosClient from '@/config/axiosClient';
// Java returns a bounded Page, not the complete .NET public catalog. Search covers only loaded options.
export async function getPublicSports(){const response=await getSports('',0,20);if(!Array.isArray(response.data?.content))throw new Error('Danh sách môn chưa hợp lệ.');return {...response,data:response.data.content};}
export const parityUserService={getMyRanks:async()=>{const {data}=await axiosClient.get('/ranks/me');if(!Array.isArray(data))throw new Error('Dữ liệu Rank chưa hợp lệ.');return data;}};
